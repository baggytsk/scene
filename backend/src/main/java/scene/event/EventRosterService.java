package scene.event;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.time.SceneTime;
import scene.common.security.SceneAuthentication;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * 신청 명단 · CSV 내보내기 (FN-10). 매 요청 지금의 행사 관리자만. 취소한 신청도 함께 보인다(환불 대상).
 * 행사가 끝나고 30일이 지나면 실명 · 연락처 · 소속 · 답 · 입금자명을 빼고 준다 (읽을 때 판정.
 * DB 칸은 {@link ApplicantInfoCleanupJob}이 같은 기준으로 비운다).
 */
@Service
public class EventRosterService {

    /** 행사가 끝나고 개인 정보를 두는 기간 (동의 문구의 '30일') */
    static final Duration KEEP = Duration.ofDays(30);
    private static final DateTimeFormatter CSV_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(SceneTime.ZONE);
    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(SceneTime.ZONE);

    private final EventStore events;
    private final EventApplicationStore store;
    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Clock clock;

    EventRosterService(EventStore events, EventApplicationStore store, JdbcClient jdbc, JsonMapper json, Clock clock) {
        this.events = events;
        this.store = store;
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    /** 개인 정보를 뺄 때가 됐나: 끝나고 30일. 취소한 행사는 취소한 날부터 */
    static boolean purged(Instant endsAt, @Nullable Instant canceledAt, Instant now) {
        Instant from = canceledAt != null && canceledAt.isBefore(endsAt) ? canceledAt : endsAt;
        return !now.isBefore(from.plus(KEEP));
    }

    /**
     * 명단: 종류별 신청 중 수 · 지금 질문 · 신청 행 전부(신청 순).
     *
     * @param purged 개인 정보를 뺀 명단인가 (행사가 끝나고 30일 지남)
     */
    public record EventRoster(List<ApplicationView.ApplicationTicket> tickets,
            List<ApplicationForm.Question> questions, boolean collectContact, boolean collectAffiliation, boolean purged, List<EventApplicant> applicants) {
    }

    /**
     * 신청 한 줄. 개인 정보 칸은 켠 항목 · 유료 · 파기 전일 때만.
     *
     * @param nickname 탈퇴 등으로 없으면 비움
     * @param answers  {질문 ID: 답} (지금 질문만)
     */
    public record EventApplicant(UUID applicationId, @Nullable String nickname, @Nullable String realName,
            UUID ticketId, String ticketName, int price, ApplicationView.ApplicationStatus status,
            ApplicationView.@Nullable CancelReason cancelReason, Instant appliedAt, @Nullable Instant canceledAt,
            @Nullable String contact, @Nullable String affiliation, @Nullable String depositorName,
            Map<String, String> answers) {
    }

    @RequiresEventManager
    @Transactional(readOnly = true)
    public EventRoster roster(UUID eventId) {
        EventStore.Row row = events.find(eventId);
        return roster(row, clock.instant());
    }

    /** CSV 내용과 파일 이름. 응답을 만드는 트랜잭션에서 내보내기 기록 한 줄 */
    public record Csv(String fileName, byte[] body) {
    }

    @RequiresEventManager
    @Transactional
    public Csv export(UUID eventId, SceneAuthentication user) {
        Instant now = clock.instant();
        EventStore.Row row = events.find(eventId);
        EventRoster roster = roster(row, now);
        jdbc.sql("""
                        INSERT INTO event_roster_exports (event_id, exported_by_user_id, row_count, created_at)
                        VALUES (:event, :user, :rows, :now)
                        """)
                .param("event", row.id())
                .param("user", user.userId())
                .param("rows", roster.applicants().size())
                .param("now", Timestamp.from(now))
                .update();
        String name = "scene-applicants-" + eventId.toString().substring(0, 8) + "-" + FILE_DATE.format(now) + ".csv";
        return new Csv(name, csv(roster));
    }

    private EventRoster roster(EventStore.Row row, Instant now) {
        ApplicationForm form = store.form(row.id()).orElse(new ApplicationForm(null, false, false, List.of(), null));
        boolean purged = purged(row.fields().endsAt(), row.canceledAt(), now);
        List<EventApplicant> applicants = jdbc.sql("""
                        SELECT a.public_id, a.status, a.cancel_reason, a.price, a.applied_at, a.canceled_at,
                               a.contact, a.affiliation, a.depositor_name, a.answers::text AS answers,
                               t.public_id AS ticket_public_id, t.name AS ticket_name, u.nickname, u.real_name
                        FROM event_applications a
                        JOIN event_ticket_types t ON t.id = a.ticket_type_id
                        JOIN users u ON u.id = a.user_id
                        WHERE a.event_id = :event
                        ORDER BY a.applied_at, a.id
                        """)
                .param("event", row.id())
                .query((rs, n) -> {
                    String reason = rs.getString("cancel_reason");
                    String answers = rs.getString("answers");
                    return new EventApplicant(rs.getObject("public_id", UUID.class), rs.getString("nickname"),
                            purged ? null : rs.getString("real_name"), rs.getObject("ticket_public_id", UUID.class),
                            rs.getString("ticket_name"), rs.getInt("price"),
                            ApplicationView.ApplicationStatus.valueOf(rs.getString("status")),
                            reason == null ? null : ApplicationView.CancelReason.valueOf(reason),
                            EventStore.instant(rs, "applied_at"), EventStore.nullableInstant(rs, "canceled_at"),
                            purged ? null : rs.getString("contact"), purged ? null : rs.getString("affiliation"),
                            purged ? null : rs.getString("depositor_name"),
                            purged || answers == null ? Map.of() : current(answers, form.questions()));
                })
                .list();
        return new EventRoster(store.tickets(row.id()).stream()
                .map(t -> EventApplicationFormService.ticket(t, true)).toList(), form.questions(),
                form.collectContact(), form.collectAffiliation(), purged, applicants);
    }

    /** 지금 질문의 답만 (모두 취소된 뒤 질문을 바꾸면 지난 질문의 답은 빠진다) */
    private Map<String, String> current(String stored, List<ApplicationForm.Question> questions) {
        Map<String, String> all = json.readValue(stored, new TypeReference<Map<String, String>>() {
        });
        Map<String, String> result = new LinkedHashMap<>();
        for (ApplicationForm.Question q : questions) {
            String answer = all.get(q.questionId().toString());
            if (answer != null) {
                result.put(q.questionId().toString(), answer);
            }
        }
        return result;
    }

    // ── CSV ──

    /** UTF-8 BOM(엑셀 한글) · 첫 줄 머리 · 켠 항목 · 유료가 있으면 입금자명 · 질문마다 한 열 */
    static byte[] csv(EventRoster roster) {
        boolean paid = roster.applicants().stream().anyMatch(a -> a.price() > 0);
        List<String> head = new ArrayList<>(List.of("닉네임", "실명", "종류", "가격", "상태", "신청 시각", "취소 시각"));
        if (roster.collectContact()) {
            head.add("연락처");
        }
        if (roster.collectAffiliation()) {
            head.add("소속");
        }
        if (paid) {
            head.add("입금자명");
        }
        roster.questions().forEach(q -> head.add(q.label()));
        StringBuilder out = new StringBuilder("﻿");
        line(out, head);
        for (EventApplicant a : roster.applicants()) {
            List<String> cells = new ArrayList<>(List.of(text(a.nickname()), text(a.realName()), a.ticketName(),
                    Integer.toString(a.price()), status(a), CSV_TIME.format(a.appliedAt()),
                    a.canceledAt() == null ? "" : CSV_TIME.format(a.canceledAt())));
            if (roster.collectContact()) {
                cells.add(text(a.contact()));
            }
            if (roster.collectAffiliation()) {
                cells.add(text(a.affiliation()));
            }
            if (paid) {
                cells.add(text(a.depositorName()));
            }
            roster.questions().forEach(q -> cells.add(text(a.answers().get(q.questionId().toString()))));
            line(out, cells);
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String status(EventApplicant a) {
        if (a.status() == ApplicationView.ApplicationStatus.APPLIED) {
            return "신청";
        }
        return a.cancelReason() == ApplicationView.CancelReason.SELF ? "본인 취소" : "신청자 사정으로 취소";
    }

    private static String text(@Nullable String value) {
        return value == null ? "" : value;
    }

    private static void line(StringBuilder out, List<String> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(cell(cells.get(i)));
        }
        out.append("\r\n");
    }

    /** 수식 주입 막기(= + - @ 탭 CR로 시작하면 앞에 ') · 쉼표 · 따옴표 · 줄바꿈이 있으면 따옴표로 감쌈 */
    static String cell(String value) {
        String v = value;
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        if (v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
            v = "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }
}
