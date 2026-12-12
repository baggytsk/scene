package scene.notification;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 알림 문구와 누르면 갈 곳을 만든다. 알림함 목록과 푸시가 같은 것을 쓴다.
 * 문구는 저장하지 않고 읽을 때 대상(동아리 · 예약 · 정기 예약)을 종류마다 한 번에 읽어 만든다.
 * 화면 경로는 앱이 정한다: 여기서는 대상 종류와 공개 ID만 준다.
 */
@Component
public class NotificationContents {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("M/d");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final String SERVICE_TITLE = "SCENE";

    private final JdbcClient jdbc;

    NotificationContents(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 알림 행 하나에서 문구에 필요한 것 */
    public record Source(long id, NotificationType type, NotificationTarget.Kind targetKind, long targetId,
            @Nullable Long actorUserId) {
    }

    /** 누르면 갈 곳. 앱이 종류에 맞는 화면 경로를 만든다 */
    public record NotificationLink(Kind kind, UUID clubId, @Nullable UUID reservationId, @Nullable UUID recurrenceId) {

        public enum Kind {
            /** 동아리 화면 (가입 결과) */
            CLUB,
            /** 동아리 관리 → 가입 신청 목록 */
            CLUB_APPLICATIONS,
            /** 그 예약 */
            RESERVATION,
            /** 예약 승인 대기 목록 */
            RESERVATION_REQUESTS,
            /** 그 정기 예약 */
            RECURRENCE
        }
    }

    public record NotificationClub(UUID id, String name) {
    }

    /** @param target 대상이 지워졌으면 비어 있다 (앱은 '삭제된 내용입니다') */
    public record Content(String title, String body, @Nullable NotificationClub club, @Nullable NotificationLink target) {
    }

    /** 알림 ID → 문구. 대상 종류마다 질의 한 번 */
    public Map<Long, Content> of(Collection<Source> sources) {
        Map<Long, ClubRow> clubs = clubs(ids(sources, NotificationTarget.Kind.CLUB));
        Map<Long, ReservationRow> reservations = reservations(ids(sources, NotificationTarget.Kind.RESERVATION));
        Map<Long, RecurrenceRow> recurrences = recurrences(ids(sources, NotificationTarget.Kind.RECURRENCE));
        Map<Long, String> actors = nicknames(sources.stream().map(Source::actorUserId)
                .filter(id -> id != null).toList());

        Map<Long, Content> result = new HashMap<>();
        for (Source source : sources) {
            result.put(source.id(), switch (source.targetKind()) {
                case CLUB -> club(source, clubs.get(source.targetId()), actors);
                case RESERVATION -> reservation(source, reservations.get(source.targetId()));
                case RECURRENCE -> recurrence(source, recurrences.get(source.targetId()));
            });
        }
        return result;
    }

    private static Content club(Source source, @Nullable ClubRow club, Map<Long, String> actors) {
        String body = switch (source.type()) {
            case CLUB_APPLIED -> nickname(actors.get(source.actorUserId())) + "님이 가입을 신청했어요";
            case CLUB_APPROVED -> "가입이 승인됐어요";
            case CLUB_REJECTED -> "가입 신청이 거절됐어요";
            case CLUB_EXPIRED -> "가입 신청이 30일 동안 처리되지 않아 끝났어요";
            default -> throw unexpected(source);
        };
        if (club == null || club.deleted()) {
            return new Content(SERVICE_TITLE, body, null, null);
        }
        NotificationLink.Kind kind = source.type() == NotificationType.CLUB_APPLIED
                ? NotificationLink.Kind.CLUB_APPLICATIONS : NotificationLink.Kind.CLUB;
        return new Content(club.name(), body, club.ref(), new NotificationLink(kind, club.publicId(), null, null));
    }

    private static Content reservation(Source source, @Nullable ReservationRow r) {
        if (r == null) {
            return new Content(SERVICE_TITLE, "삭제된 예약이에요", null, null);
        }
        String at = r.resourceName() + " " + when(r.startsAt());
        String body = switch (source.type()) {
            case RESERVATION_REQUESTED -> at + " 예약 신청이 들어왔어요";
            case RESERVATION_AUTO_CONFIRMED -> at + " 예약이 잡혔어요";
            case RESERVATION_CONFIRMED -> at + " 예약이 확정됐어요";
            case RESERVATION_REJECTED -> at + " 예약이 거절됐어요";
            case RESERVATION_CANCELED -> at + " 예약이 취소됐어요";
            case RESERVATION_ASSIGNED -> at + " 예약의 담당자가 됐어요";
            case RESERVATION_STARTING -> r.resourceName() + " 예약이 10분 뒤 시작해요";
            case RESERVATION_ENDING -> r.resourceName() + " 예약이 10분 뒤 끝나요";
            default -> throw unexpected(source);
        };
        if (r.club().deleted()) {
            return new Content(SERVICE_TITLE, body, null, null);
        }
        NotificationLink.Kind kind = source.type() == NotificationType.RESERVATION_REQUESTED
                ? NotificationLink.Kind.RESERVATION_REQUESTS : NotificationLink.Kind.RESERVATION;
        return new Content(r.club().name(), body, r.club().ref(),
                new NotificationLink(kind, r.club().publicId(), r.publicId(), null));
    }

    private static Content recurrence(Source source, @Nullable RecurrenceRow r) {
        if (r == null) {
            return new Content(SERVICE_TITLE, "삭제된 정기 예약이에요", null, null);
        }
        String name = "정기 예약 '" + r.name() + "'";
        String body = switch (source.type()) {
            case RECURRING_RESERVATION_ASSIGNED -> name + "의 담당자가 됐어요";
            case RECURRING_RESERVATION_CHANGED -> name + "의 요일 · 시각이 바뀌었어요";
            case RECURRING_RESERVATION_CANCELED -> name + "의 남은 회차가 취소됐어요";
            case RECURRING_RESERVATION_OWNER_CHANGED -> name + " 담당자가 동아리를 나가 소유자에게 넘어갔어요";
            default -> throw unexpected(source);
        };
        if (r.club().deleted()) {
            return new Content(SERVICE_TITLE, body, null, null);
        }
        return new Content(r.club().name(), body, r.club().ref(),
                new NotificationLink(NotificationLink.Kind.RECURRENCE, r.club().publicId(), null, r.publicId()));
    }

    /** 서울 시각 "12/14(일) 19:00" */
    static String when(Instant at) {
        var local = at.atZone(SEOUL);
        return DATE.format(local) + "(" + local.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.KOREAN) + ") "
                + TIME.format(local);
    }

    private static String nickname(@Nullable String nickname) {
        return nickname == null ? "(탈퇴한 회원)" : nickname;
    }

    private static IllegalStateException unexpected(Source source) {
        return new IllegalStateException("알림 종류와 대상이 맞지 않음: " + source.type() + " " + source.targetKind());
    }

    private static Set<Long> ids(Collection<Source> sources, NotificationTarget.Kind kind) {
        Set<Long> ids = new HashSet<>();
        for (Source source : sources) {
            if (source.targetKind() == kind) {
                ids.add(source.targetId());
            }
        }
        return ids;
    }

    private Map<Long, ClubRow> clubs(Set<Long> ids) {
        Map<Long, ClubRow> result = new HashMap<>();
        if (!ids.isEmpty()) {
            jdbc.sql("SELECT id, public_id, name, deleted_at IS NOT NULL AS deleted FROM clubs WHERE id IN (:ids)")
                    .param("ids", ids)
                    .query((rs, n) -> result.put(rs.getLong("id"), new ClubRow(rs.getObject("public_id", UUID.class),
                            rs.getString("name"), rs.getBoolean("deleted"))))
                    .list();
        }
        return result;
    }

    private Map<Long, ReservationRow> reservations(Set<Long> ids) {
        Map<Long, ReservationRow> result = new HashMap<>();
        if (!ids.isEmpty()) {
            jdbc.sql("""
                            SELECT r.id, r.public_id, r.starts_at, res.name AS resource_name,
                                   c.public_id AS club_public_id, c.name AS club_name, c.deleted_at IS NOT NULL AS deleted
                            FROM reservations r
                            JOIN resources res ON res.id = r.resource_id
                            JOIN clubs c ON c.id = r.club_id
                            WHERE r.id IN (:ids)
                            """)
                    .param("ids", ids)
                    .query((rs, n) -> result.put(rs.getLong("id"), new ReservationRow(
                            rs.getObject("public_id", UUID.class), rs.getString("resource_name"),
                            rs.getTimestamp("starts_at").toInstant(), new ClubRow(
                            rs.getObject("club_public_id", UUID.class), rs.getString("club_name"),
                            rs.getBoolean("deleted")))))
                    .list();
        }
        return result;
    }

    private Map<Long, RecurrenceRow> recurrences(Set<Long> ids) {
        Map<Long, RecurrenceRow> result = new HashMap<>();
        if (!ids.isEmpty()) {
            jdbc.sql("""
                            SELECT rr.id, rr.public_id, rr.name,
                                   c.public_id AS club_public_id, c.name AS club_name, c.deleted_at IS NOT NULL AS deleted
                            FROM recurring_reservations rr
                            JOIN clubs c ON c.id = rr.club_id
                            WHERE rr.id IN (:ids)
                            """)
                    .param("ids", ids)
                    .query((rs, n) -> result.put(rs.getLong("id"), new RecurrenceRow(
                            rs.getObject("public_id", UUID.class), rs.getString("name"), new ClubRow(
                            rs.getObject("club_public_id", UUID.class), rs.getString("club_name"),
                            rs.getBoolean("deleted")))))
                    .list();
        }
        return result;
    }

    private Map<Long, String> nicknames(List<Long> ids) {
        Map<Long, String> result = new HashMap<>();
        if (!ids.isEmpty()) {
            jdbc.sql("SELECT id, nickname FROM users WHERE id IN (:ids)")
                    .param("ids", new HashSet<>(ids))
                    .query((rs, n) -> {
                        String nickname = rs.getString("nickname");
                        if (nickname != null) {
                            result.put(rs.getLong("id"), nickname);
                        }
                        return null;
                    })
                    .list();
        }
        return result;
    }

    private record ClubRow(UUID publicId, String name, boolean deleted) {

        NotificationClub ref() {
            return new NotificationClub(publicId, name);
        }
    }

    private record ReservationRow(UUID publicId, String resourceName, Instant startsAt, ClubRow club) {
    }

    private record RecurrenceRow(UUID publicId, String name, ClubRow club) {
    }
}
