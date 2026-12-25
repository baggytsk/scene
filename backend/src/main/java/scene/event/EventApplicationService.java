package scene.event;

import java.nio.ByteBuffer;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;
import scene.photo.PhotoKeys;
import scene.photo.PhotoUrls;
import scene.user.ProfileText;
import scene.user.User;
import scene.user.UserRepository;

/**
 * 행사 신청 · 본인 취소 · 내가 신청한 행사 (FN-10 · FN-49). 신청 · 취소는 행사 행 {@code FOR SHARE}를 먼저 잡고
 * 정원은 종류 행 조건부 UPDATE로 지킨다 (양식 저장 · 행사 취소 · 지우기의 {@code FOR UPDATE}와 겹친다).
 */
@Service
public class EventApplicationService {

    /** 한 사람이 한 행사에 만들 수 있는 신청 행 (신청 · 취소 되풀이로 '환불 대상' 푸시가 쏟아지지 않게) */
    static final int MAX_ROWS = 3;
    static final int SHORT_ANSWER_MAX = 200;
    static final int PAGE_SIZE = 30;

    private final EventStore events;
    private final EventApplicationStore store;
    private final EventAccess access;
    private final UserRepository users;
    private final NotificationWriter notifications;
    private final JdbcClient jdbc;
    private final PhotoUrls photoUrls;
    private final Clock clock;

    EventApplicationService(EventStore events, EventApplicationStore store, EventAccess access, UserRepository users,
            NotificationWriter notifications, JdbcClient jdbc, PhotoUrls photoUrls, Clock clock) {
        this.events = events;
        this.store = store;
        this.access = access;
        this.users = users;
        this.notifications = notifications;
        this.jdbc = jdbc;
        this.photoUrls = photoUrls;
        this.clock = clock;
    }

    /**
     * 신청 요청. 글자는 컨트롤러가 정리했다.
     *
     * @param realName 회원 실명이 비었을 때만 필요 (있으면 무시)
     * @param agreed   제3자 제공(주최 측) 동의
     */
    record ApplyInput(UUID ticketId, @Nullable String realName, @Nullable String contact,
            @Nullable String affiliation, @Nullable String depositorName, boolean depositConfirmed,
            Map<String, String> answers, boolean agreed) {
    }

    /** 공개 행사 · 앱 안 신청 · 마감 전. 주최자도 자기 행사에 신청할 수 있다. 알림은 없다 */
    @NoEventManager("로그인 회원 누구나")
    @Transactional
    public ApplicationView.ApplicationCreated apply(UUID eventId, long userId, ApplyInput input) {
        Instant now = clock.instant();
        EventStore.Row row = events.lockShared(eventId);
        ApplicationForm form = openForm(row, now);
        if (store.mine(row.id(), userId, false).isPresent()) {
            throw new SceneException(ErrorCode.APPLICATION_EXISTS);
        }
        ApplicationForm.Ticket ticket = store.tickets(row.id()).stream()
                .filter(t -> t.publicId().equals(input.ticketId()))
                .findFirst()
                .orElseThrow(() -> EventService.invalid("ticketId", "이 행사의 신청 종류가 아닙니다"));
        User user = users.findById(userId).orElseThrow();
        if (user.getRealName() == null) {
            if (input.realName() == null) {
                throw new SceneException(ErrorCode.REAL_NAME_REQUIRED);
            }
            user.enterRealName(input.realName(), now);
        }
        Map<String, String> answers = check(form, ticket, input);
        if (store.rowCount(row.id(), userId) >= MAX_ROWS) {
            throw new SceneException(ErrorCode.APPLY_LIMIT);
        }
        if (!store.take(ticket.id())) {
            throw new SceneException(ErrorCode.TICKET_FULL);
        }
        boolean paid = ticket.price() > 0;
        UUID applicationId = store.insert(row.id(), ticket.id(), userId, ticket.price(),
                form.collectContact() ? input.contact() : null,
                form.collectAffiliation() ? input.affiliation() : null,
                paid ? input.depositorName() : null, answers, now);
        return new ApplicationView.ApplicationCreated(applicationId, ticket.publicId(), now);
    }

    /** 신청 중 · 마감 전만. 유료면 행사 관리자에게 '환불 대상' 알림 */
    @NoEventManager("신청한 본인")
    @Transactional
    public void cancel(UUID eventId, long userId) {
        Instant now = clock.instant();
        EventStore.Row row = events.lockShared(eventId);
        openForm(row, now);
        EventApplicationStore.Mine mine = store.mine(row.id(), userId, true)
                .orElseThrow(() -> new SceneException(ErrorCode.EVENT_APPLICATION_NOT_FOUND));
        store.cancel(mine.id(), ApplicationView.CancelReason.SELF.name(), now);
        store.release(mine.ticketId());
        if (mine.price() > 0) {
            Set<Long> managers = access.managers(row.id());
            managers.remove(userId);
            notifications.write(managers, NotificationType.EVENT_APPLICATION_CANCELED,
                    NotificationTarget.event(row.id()), userId, userId, now);
        }
    }

    /** 신청 · 취소를 받는 행사의 양식. 공개가 아니면 404, 취소 행사는 409, 그 밖에 못 받으면 {@code APPLY_CLOSED} */
    private ApplicationForm openForm(EventStore.Row row, Instant now) {
        if (row.status() == EventStatus.CANCELED) {
            throw new SceneException(ErrorCode.EVENT_CANCELED);
        }
        if (row.status() != EventStatus.PUBLISHED) {
            throw new SceneException(ErrorCode.EVENT_NOT_FOUND);
        }
        if (row.fields().applyMethod() != ApplyMethod.IN_APP) {
            throw new SceneException(ErrorCode.APPLY_CLOSED);
        }
        ApplicationForm form = store.form(row.id())
                .orElseThrow(() -> new SceneException(ErrorCode.APPLY_CLOSED));
        if (!now.isBefore(form.deadline(row.applyUntil()))) {
            throw new SceneException(ErrorCode.APPLY_CLOSED);
        }
        return form;
    }

    /** 동의 · 켠 항목 · 유료 입금 · 질문 답. 정리한 답을 돌려준다 (빈 선택 답은 뺌) */
    private static Map<String, String> check(ApplicationForm form, ApplicationForm.Ticket ticket, ApplyInput in) {
        if (!in.agreed()) {
            throw EventService.invalid("agreed", "주최 측 정보 제공에 동의해야 신청할 수 있습니다");
        }
        field("contact", form.collectContact(), in.contact());
        field("affiliation", form.collectAffiliation(), in.affiliation());
        boolean paid = ticket.price() > 0;
        field("depositorName", paid, in.depositorName());
        if (paid && !in.depositConfirmed()) {
            throw EventService.invalid("depositConfirmed", "입금했는지 확인해 주세요");
        }
        Map<String, ApplicationForm.Question> questions = new HashMap<>();
        form.questions().forEach(q -> questions.put(q.questionId().toString(), q));
        Map<String, String> answers = new HashMap<>();
        for (Map.Entry<String, String> entry : in.answers().entrySet()) {
            ApplicationForm.Question q = questions.get(entry.getKey());
            if (q == null) {
                throw EventService.invalid("answers", "이 양식에 없는 질문입니다");
            }
            String answer = ProfileText.clean(entry.getValue());
            if (answer == null) {
                continue;
            }
            boolean ok = q.kind() == ApplicationForm.QuestionKind.CHOICE ? q.options().contains(answer)
                    : answer.length() <= SHORT_ANSWER_MAX;
            if (!ok) {
                throw EventService.invalid("answers", "'" + q.label() + "' 답을 확인해 주세요");
            }
            answers.put(entry.getKey(), answer);
        }
        String missing = form.questions().stream()
                .filter(q -> q.required() && !answers.containsKey(q.questionId().toString()))
                .map(ApplicationForm.Question::label)
                .collect(Collectors.joining(", "));
        if (!missing.isEmpty()) {
            throw EventService.invalid("answers", "필수 질문에 답해 주세요: " + missing);
        }
        return answers;
    }

    /** 켠 항목은 필수, 끈 항목은 보내면 400 */
    private static void field(String name, boolean enabled, @Nullable String value) {
        if (enabled && value == null) {
            throw EventService.invalid(name, "필수 항목입니다");
        }
        if (!enabled && value != null) {
            throw EventService.invalid(name, "받지 않는 항목입니다");
        }
    }

    // ── 행사 상세 ──

    /** 행사 상세의 신청 칸. 앱 안 신청 행사가 아니면 비움 */
    ApplicationView.@Nullable EventApply applyInfo(EventStore.Row row, @Nullable Long userId, boolean manager) {
        if (row.fields().applyMethod() != ApplyMethod.IN_APP) {
            return null;
        }
        Instant now = clock.instant();
        ApplicationForm form = store.form(row.id()).orElse(null);
        List<ApplicationForm.Ticket> tickets = form == null ? List.of() : store.tickets(row.id());
        Instant deadline = form == null ? null : form.deadline(row.applyUntil());
        ApplicationView.ApplyState state;
        if (tickets.isEmpty()) {
            state = ApplicationView.ApplyState.PREPARING;
        } else if (row.status() == EventStatus.CANCELED || !now.isBefore(deadline)) {
            state = ApplicationView.ApplyState.CLOSED;
        } else if (tickets.stream().allMatch(ApplicationForm.Ticket::full)) {
            state = ApplicationView.ApplyState.FULL;
        } else {
            state = ApplicationView.ApplyState.OPEN;
        }
        ApplicationView.MyApplicationRef mine = userId == null ? null : store.mine(row.id(), userId, false)
                .map(m -> new ApplicationView.MyApplicationRef(m.publicId(), m.ticketPublicId()))
                .orElse(null);
        return new ApplicationView.EventApply(state, row.weekly() == null || form == null ? deadline : form.closesAt(),
                tickets.stream().map(t -> EventApplicationFormService.ticket(t, manager)).toList(), mine);
    }

    // ── 내가 신청한 행사 ──

    public enum Scope {
        /** 끝나지 않은 행사, 시작 순 */
        UPCOMING,
        /** 끝난 행사, 끝 순 역순 */
        PAST
    }

    /** 행사마다 마지막 신청 하나 (취소 포함). 지운 행사는 빼고 30개씩 */
    @Transactional(readOnly = true)
    public ApplicationView.MyApplications mine(long userId, Scope scope, @Nullable String cursor) {
        boolean upcoming = scope == Scope.UPCOMING;
        Cursor after = cursor == null ? null : Cursor.decode(cursor);
        String keyColumn = upcoming ? "e.starts_at" : "e.last_ends_at";
        String keyset = after == null ? ""
                : upcoming ? " AND (e.starts_at, e.id) > (:key, :eventId)" : " AND (e.last_ends_at, e.id) < (:key, :eventId)";
        record Row(long eventId, Instant key, ApplicationView.MyApplication item) {
        }
        JdbcClient.StatementSpec spec = jdbc.sql("""
                        SELECT a.*, e.public_id AS event_public_id, e.status AS event_status, e.kind, e.title,
                               e.starts_at, e.ends_at, e.last_ends_at, e.weekly_days, e.weekly_until, e.place_name,
                               (SELECT p.public_id FROM event_photos ep JOIN photos p ON p.id = ep.photo_id
                                WHERE ep.event_id = e.id ORDER BY ep.position LIMIT 1) AS poster
                        FROM (SELECT DISTINCT ON (a.event_id) a.event_id, a.public_id, a.status, a.cancel_reason,
                                     a.price, a.applied_at, a.canceled_at, t.public_id AS ticket_public_id,
                                     t.name AS ticket_name
                              FROM event_applications a JOIN event_ticket_types t ON t.id = a.ticket_type_id
                              WHERE a.user_id = :user
                              ORDER BY a.event_id, a.applied_at DESC, a.id DESC) a
                        JOIN events e ON e.id = a.event_id AND e.deleted_at IS NULL
                        WHERE """ + (upcoming ? " e.last_ends_at > :now" : " e.last_ends_at <= :now") + keyset + """
                         ORDER BY %1$s %2$s, e.id %2$s
                        LIMIT :limit
                        """.formatted(keyColumn, upcoming ? "ASC" : "DESC"))
                .param("user", userId)
                .param("now", Timestamp.from(clock.instant()))
                .param("limit", PAGE_SIZE + 1);
        if (after != null) {
            spec = spec.param("key", Timestamp.from(after.key())).param("eventId", after.eventId());
        }
        List<Row> rows = spec.query((rs, n) -> {
                    UUID poster = rs.getObject("poster", UUID.class);
                    String reason = rs.getString("cancel_reason");
                    Instant startsAt = EventStore.instant(rs, "starts_at");
                    Instant endsAt = EventStore.instant(rs, "ends_at");
                    return new Row(rs.getLong("event_id"), upcoming ? startsAt : EventStore.instant(rs, "last_ends_at"),
                            new ApplicationView.MyApplication(rs.getObject("public_id", UUID.class),
                                    ApplicationView.ApplicationStatus.valueOf(rs.getString("status")),
                                    reason == null ? null : ApplicationView.CancelReason.valueOf(reason),
                                    rs.getObject("ticket_public_id", UUID.class), rs.getString("ticket_name"),
                                    rs.getInt("price"), EventStore.instant(rs, "applied_at"),
                                    EventStore.nullableInstant(rs, "canceled_at"),
                                    new ApplicationView.MyEvent(rs.getObject("event_public_id", UUID.class),
                                            EventStatus.valueOf(rs.getString("event_status")),
                                            OldEventKind.valueOf(rs.getString("kind")), rs.getString("title"),
                                            startsAt, endsAt, rs.getString("place_name"),
                                            poster == null ? null
                                                    : photoUrls.published(poster, PhotoKeys.Variant.THUMB),
                                            WeeklyClass.read(rs))));
                })
                .list();
        boolean more = rows.size() > PAGE_SIZE;
        List<Row> page = more ? rows.subList(0, PAGE_SIZE) : rows;
        String next = more ? new Cursor(page.getLast().key(), page.getLast().eventId()).encode() : null;
        return new ApplicationView.MyApplications(page.stream().map(Row::item).toList(), next);
    }

    /** 다음 쪽 커서: 마지막 줄의 정렬 시각 + 행사 내부 번호 (앱에는 불투명한 문자열) */
    private record Cursor(Instant key, long eventId) {

        String encode() {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    ByteBuffer.allocate(24).putLong(key.getEpochSecond()).putLong(key.getNano()).putLong(eventId)
                            .array());
        }

        static Cursor decode(String cursor) {
            byte[] bytes;
            try {
                bytes = Base64.getUrlDecoder().decode(cursor);
            } catch (IllegalArgumentException e) {
                throw new SceneException(ErrorCode.VALIDATION_FAILED);
            }
            if (bytes.length != 24) {
                throw new SceneException(ErrorCode.VALIDATION_FAILED);
            }
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            return new Cursor(Instant.ofEpochSecond(buffer.getLong(), buffer.getLong()), buffer.getLong());
        }
    }
}
