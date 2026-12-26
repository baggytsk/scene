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
import java.util.stream.Collectors;
import java.util.stream.Stream;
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

    /**
     * 이 서버가 아는 알림만 고르는 조건. 서버를 앞 버전으로 되돌리면 모르는 종류가 DB에 남아 있을 수 있다.
     * 읽다가 실패하면 모든 푸시와 그 회원의 알림함이 멈추므로 모르는 것은 건너뛴다
     */
    static final String KNOWN = "(type IN (" + names(NotificationType.values()) + ") AND target_type IN ("
            + names(NotificationTarget.Kind.values()) + "))";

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

    /**
     * 누르면 갈 곳. 앱이 종류에 맞는 화면 경로를 만든다.
     * {@code clubId}는 동아리 안 대상에만 있다 (개인 행사 · 검수 목록은 동아리가 없다)
     */
    public record NotificationLink(Kind kind, @Nullable UUID clubId, @Nullable UUID reservationId,
            @Nullable UUID recurrenceId, @Nullable UUID postId, @Nullable UUID eventId,
            @Nullable UUID noticeId) {

        NotificationLink(Kind kind, @Nullable UUID clubId, @Nullable UUID reservationId, @Nullable UUID recurrenceId,
                @Nullable UUID postId, @Nullable UUID eventId) {
            this(kind, clubId, reservationId, recurrenceId, postId, eventId, null);
        }

        public enum Kind {
            /** 동아리 화면 (가입 결과) */
            CLUB,
            /** 동아리 관리 → 가입 신청 목록 */
            CLUB_APPLICATIONS,
            /** 내 동아리 프로필 (운영진이 기수를 바꿈) */
            CLUB_PROFILE,
            /** 그 예약 */
            RESERVATION,
            /** 그 물품 예약 */
            ITEM_RESERVATION,
            /** 예약 승인 대기 목록 */
            RESERVATION_REQUESTS,
            /** 그 정기 예약 */
            RECURRENCE,
            /** 게시판 글 하나 */
            POST,
            /** 동아리 게시판 (지운 글 알림) */
            CLUB_BOARD,
            /** 행사 하나 */
            EVENT,
            /** 서비스 관리자의 검수 대기 목록 */
            ADMIN_REVIEWS,
            /** 서비스 관리자의 신고 처리 목록 */
            ADMIN_REPORTS,
            /** 서비스 공지 하나 */
            SERVICE_NOTICE,
            /** 약관 보기 */
            TERMS,
            /** 이동할 내용은 없지만 푸시로 알려야 하는 것 (지워진 내용). 앱은 알림함을 연다 */
            NOTIFICATIONS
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
        Map<Long, PostRow> posts = posts(ids(sources, NotificationTarget.Kind.POST));
        Map<Long, ReviewRow> reviews = reviews(ids(sources, NotificationTarget.Kind.EVENT_REVIEW));
        Map<Long, EventRow> events = events(ids(sources, NotificationTarget.Kind.EVENT));
        Map<Long, String> reports = reports(ids(sources, NotificationTarget.Kind.REPORT));
        Map<Long, NoticeRow> notices = notices(ids(sources, NotificationTarget.Kind.SERVICE_NOTICE));
        Map<Long, String> actors = nicknames(sources.stream().map(Source::actorUserId)
                .filter(id -> id != null).toList());
        Map<String, String> clubNicknames = clubNicknames(sources, posts);

        Map<Long, Content> result = new HashMap<>();
        for (Source source : sources) {
            result.put(source.id(), switch (source.targetKind()) {
                case CLUB -> club(source, clubs.get(source.targetId()), actors);
                case RESERVATION -> reservation(source, reservations.get(source.targetId()));
                case RECURRENCE -> recurrence(source, recurrences.get(source.targetId()));
                case POST -> post(source, posts.get(source.targetId()), actors, clubNicknames);
                case EVENT_REVIEW -> eventReview(source, reviews.get(source.targetId()));
                case EVENT -> event(source, events.get(source.targetId()), actors);
                case REPORT -> report(source, reports.get(source.targetId()));
                case SERVICE_NOTICE -> serviceNotice(notices.get(source.targetId()));
            });
        }
        return result;
    }

    private static Content club(Source source, @Nullable ClubRow club, Map<Long, String> actors) {
        String body = switch (source.type()) {
            case CLUB_APPLIED -> nickname(actors.get(source.actorUserId())) + "님이 가입을 신청했어요";
            case CLUB_APPROVED -> "가입이 승인됐어요";
            case CLUB_REJECTED -> "가입 신청이 거절됐어요";
            case CLUB_OWNER_ASSIGNED -> "이 동아리의 소유자가 됐어요";
            case CLUB_OWNER_CHANGED -> "SCENE 운영팀이 동아리 소유자를 바꿨어요. 궁금한 점은 문의해 주세요";
            case CLUB_OWNER_WITHDRAWING -> "탈퇴를 신청한 소유자가 있어요. 새 소유자를 정해 주세요";
            case CLUB_EXPIRED -> "가입 신청이 30일 동안 처리되지 않아 끝났어요";
            // 문구를 저장하지 않으므로 바뀐 값은 적지 않는다. 적으면 그 뒤에 또 바꿨을 때 옛 알림까지 달라진다
            case CLUB_COHORT_CHANGED -> "운영진이 내 기수를 바꿨어요";
            case CLUB_RENAMED -> "동아리 이름이 바뀌었어요";
            default -> throw unexpected(source);
        };
        if (club == null || club.deleted()) {
            return new Content(SERVICE_TITLE, body, null, null);
        }
        NotificationLink.Kind kind = switch (source.type()) {
            case CLUB_APPLIED -> NotificationLink.Kind.CLUB_APPLICATIONS;
            case CLUB_COHORT_CHANGED -> NotificationLink.Kind.CLUB_PROFILE;
            default -> NotificationLink.Kind.CLUB;
        };
        return new Content(club.name(), body, club.ref(), new NotificationLink(kind, club.publicId(), null, null, null, null));
    }

    private static Content reservation(Source source, @Nullable ReservationRow r) {
        if (r == null) {
            return new Content(SERVICE_TITLE, "삭제된 예약이에요", null, null);
        }
        if (r.item()) {
            return itemReservation(source, r);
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
            case RESERVATION_ENDING -> r.resourceName() + " 예약이 10분 뒤 끝나요"
                    + (r.returnRecord() ? ". 끝나면 담당자가 사용 후 기록을 남길 수 있어요" : "");
            default -> throw unexpected(source);
        };
        if (r.club().deleted()) {
            return new Content(SERVICE_TITLE, body, null, null);
        }
        NotificationLink.Kind kind = source.type() == NotificationType.RESERVATION_REQUESTED
                ? NotificationLink.Kind.RESERVATION_REQUESTS : NotificationLink.Kind.RESERVATION;
        return new Content(r.club().name(), body, r.club().ref(),
                new NotificationLink(kind, r.club().publicId(), r.publicId(), null, null, null));
    }

    /** 물품은 날짜로 빌린다. 끝은 반납일 다음 날 0시라 하루를 뺀다 */
    private static Content itemReservation(Source source, ReservationRow r) {
        String at = r.resourceName() + " " + DATE.format(r.startsAt().atZone(SEOUL));
        String due = DATE.format(r.endsAt().atZone(SEOUL).minusDays(1));
        String body = switch (source.type()) {
            case RESERVATION_REQUESTED -> at + " 대여 신청이 들어왔어요";
            case RESERVATION_AUTO_CONFIRMED -> at + " 대여 예약이 잡혔어요";
            case RESERVATION_CONFIRMED -> at + " 대여 예약이 확정됐어요";
            case RESERVATION_REJECTED -> at + " 대여 신청이 거절됐어요";
            case RESERVATION_CANCELED -> at + " 대여 예약이 취소됐어요";
            case RESERVATION_ENDING -> r.resourceName() + " 반납일은 " + due + "이에요. 돌려준 뒤 반납하기를 눌러 주세요";
            case ITEM_OVERDUE -> "아직 반납되지 않았어요: " + r.resourceName() + " (반납일 " + due + ")";
            default -> throw unexpected(source);
        };
        if (r.club().deleted()) {
            return new Content(SERVICE_TITLE, body, null, null);
        }
        return new Content(r.club().name(), body, r.club().ref(), new NotificationLink(
                NotificationLink.Kind.ITEM_RESERVATION, r.club().publicId(), r.publicId(), null, null, null));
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
                new NotificationLink(NotificationLink.Kind.RECURRENCE, r.club().publicId(), null, r.publicId(), null, null));
    }

    /**
     * 게시판 글. 문구는 지금 글 행으로 만든다 (일정 알림에 시각을 넣지 않는 이유: 일정을 떼거나 다시 바꾸면 달라짐).
     * 지운 글이면 이동을 비운다. 단 지움 알림은 동아리 게시판으로 보낸다 (비우면 푸시가 건너뛴다)
     */
    private static Content post(Source source, @Nullable PostRow p, Map<Long, String> actors,
            Map<String, String> clubNicknames) {
        if (p == null) {
            return new Content(SERVICE_TITLE, "삭제된 글이에요", null, null);
        }
        String title = shortTitle(p.title());
        String actor = source.actorUserId() == null ? null
                : clubNicknames.getOrDefault(p.clubId() + ":" + source.actorUserId(), actors.get(source.actorUserId()));
        String body = switch (source.type()) {
            case NOTICE_POSTED -> "새 공지: " + title;
            case NOTICE_SCHEDULE_CHANGED -> "공지 '" + title + "' 일정이 바뀌었어요";
            case POST_COMMENTED -> nickname(actor) + "님이 '" + title + "'에 댓글을 달았어요";
            case COMMENT_REPLIED -> nickname(actor) + "님이 내 댓글에 답글을 달았어요";
            case POST_REMOVED -> "내 글 '" + title + "'이 운영진에 의해 삭제됐어요";
            default -> throw unexpected(source);
        };
        if (p.club().deleted()) {
            return new Content(SERVICE_TITLE, body, null, null);
        }
        NotificationLink link;
        if (source.type() == NotificationType.POST_REMOVED) {
            link = new NotificationLink(NotificationLink.Kind.CLUB_BOARD, p.club().publicId(), null, null, null, null);
        } else if (p.deleted()) {
            link = null;
        } else {
            link = new NotificationLink(NotificationLink.Kind.POST, p.club().publicId(), null, null, p.publicId(), null);
        }
        return new Content(p.club().name(), body, p.club().ref(), link);
    }

    /**
     * 행사 검수. 문구는 회차 종류(새 행사 · 수정본)로 갈리고 반려 사유는 회차에서 읽는다.
     * 검수 요청은 서비스 관리자의 검수 목록으로, 결과는 그 행사로 간다. 지운 행사면 이동을 비운다
     */
    private static Content eventReview(Source source, @Nullable ReviewRow r) {
        if (r == null) {
            return new Content(SERVICE_TITLE, "삭제된 행사예요", null, null);
        }
        String title = shortTitle(r.title());
        boolean change = r.change();
        String body = switch (source.type()) {
            case EVENT_REVIEW_REQUESTED -> (change ? "행사 수정 검수 요청: " : "새 행사 검수 요청: ") + title;
            case EVENT_APPROVED -> change ? "행사 '" + title + "' 수정이 반영됐어요" : "행사 '" + title + "'이 공개됐어요";
            case EVENT_REJECTED -> (change ? "행사 '" + title + "' 수정이 반려됐어요: " : "행사 '" + title + "'이 반려됐어요: ")
                    + shorten(r.rejectReason() == null ? "" : r.rejectReason(), 40);
            default -> throw unexpected(source);
        };
        NotificationClub club = r.club() == null || r.club().deleted() ? null : r.club().ref();
        NotificationLink link = null;
        if (!r.deleted()) {
            link = source.type() == NotificationType.EVENT_REVIEW_REQUESTED
                    ? new NotificationLink(NotificationLink.Kind.ADMIN_REVIEWS, null, null, null, null, null)
                    : new NotificationLink(NotificationLink.Kind.EVENT, null, null, null, null, r.eventPublicId());
        }
        return new Content(SERVICE_TITLE, body, club, link);
    }

    /** 제목은 20자까지 (넘으면 뒤에 …) */
    private static Content event(Source source, @Nullable EventRow e, Map<Long, String> actors) {
        if (e == null) {
            return new Content(SERVICE_TITLE, "삭제된 행사예요", null, null);
        }
        String actor = nickname(source.actorUserId() == null ? null : actors.get(source.actorUserId()));
        String body = switch (source.type()) {
            case EVENT_COMMENTED -> actor + "님이 '" + shortTitle(e.title()) + "'에 댓글을 달았어요";
            case EVENT_COMMENT_REPLIED -> actor + "님이 내 댓글에 답글을 달았어요";
            case EVENT_CANCELED -> "'" + shortTitle(e.title()) + "' 행사가 취소됐어요";
            case EVENT_CHANGED -> "'" + shortTitle(e.title()) + "' 일시 · 장소가 바뀌었어요";
            case EVENT_DEADLINE -> "스크랩한 '" + shortTitle(e.title()) + "' 신청 마감이 다가왔어요";
            case EVENT_APPLICATION_CANCELED -> actor + "님이 '" + shortTitle(e.title()) + "' 유료 신청을 취소했어요 (환불 대상)";
            default -> throw unexpected(source);
        };
        NotificationClub club = e.club() == null || e.club().deleted() ? null : e.club().ref();
        // 신고 처리로 지운 행사의 취소 알림: 갈 곳은 없어도 신청자에게 푸시는 가야 한다
        NotificationLink link = e.deleted() ? source.type() == NotificationType.EVENT_CANCELED ? link(
                NotificationLink.Kind.NOTIFICATIONS) : null
                : new NotificationLink(NotificationLink.Kind.EVENT, null, null, null, null, e.publicId());
        return new Content(SERVICE_TITLE, body, club, link);
    }

    /** @param targetType 신고 대상 종류. 신고가 지워졌으면 없음 */
    private static Content report(Source source, @Nullable String targetType) {
        String what = switch (targetType == null ? "" : targetType) {
            case "POST" -> "글";
            case "POST_COMMENT", "EVENT_COMMENT" -> "댓글";
            case "EVENT" -> "행사";
            case "CLUB" -> "동아리";
            case "USER" -> "프로필";
            default -> "내용";
        };
        return switch (source.type()) {
            case REPORT_RECEIVED -> new Content(SERVICE_TITLE, "새 신고가 들어왔어요 (" + what + ")", null,
                    link(NotificationLink.Kind.ADMIN_REPORTS));
            case CONTENT_REMOVED -> new Content(SERVICE_TITLE, switch (what) {
                case "동아리" -> "신고를 확인해 내 동아리의 소개와 대표 사진을 지웠어요";
                case "프로필" -> "신고를 확인해 내 닉네임 · 소개 · 사진을 지웠어요. 닉네임을 새로 정해 주세요";
                default -> "신고를 확인해 내 " + what + (what.equals("행사") ? "를" : "을") + " 지웠어요";
            }, null, link(NotificationLink.Kind.TERMS));
            default -> throw unexpected(source);
        };
    }

    /** 본문 화면이 없는 옛 앱에서도 뜻이 통하게 제목을 줄이지 않는다 */
    private static Content serviceNotice(@Nullable NoticeRow notice) {
        if (notice == null || notice.removed()) {
            return new Content(SERVICE_TITLE, "내린 공지예요", null, null);
        }
        return new Content(SERVICE_TITLE, "공지: " + notice.title(), null, new NotificationLink(
                NotificationLink.Kind.SERVICE_NOTICE, null, null, null, null, null, notice.publicId()));
    }

    private static NotificationLink link(NotificationLink.Kind kind) {
        return new NotificationLink(kind, null, null, null, null, null);
    }

    static String shortTitle(String title) {
        return shorten(title, 20);
    }

    private static String shorten(String text, int max) {
        return text.codePointCount(0, text.length()) <= max ? text
                : text.substring(0, text.offsetByCodePoints(0, max)) + "…";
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

    private Map<Long, NoticeRow> notices(Set<Long> ids) {
        Map<Long, NoticeRow> result = new HashMap<>();
        if (!ids.isEmpty()) {
            jdbc.sql("SELECT id, public_id, title, removed_at IS NOT NULL AS removed FROM service_notices WHERE id IN (:ids)")
                    .param("ids", ids)
                    .query((rs, n) -> result.put(rs.getLong("id"), new NoticeRow(rs.getObject("public_id", UUID.class),
                            rs.getString("title"), rs.getBoolean("removed"))))
                    .list();
        }
        return result;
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
                            SELECT r.id, r.public_id, r.starts_at, r.ends_at, res.name AS resource_name,
                                   res.kind = 'ITEM' AS item, res.return_record_enabled,
                                   c.public_id AS club_public_id, c.name AS club_name, c.deleted_at IS NOT NULL AS deleted
                            FROM reservations r
                            JOIN resources res ON res.id = r.resource_id
                            JOIN clubs c ON c.id = r.club_id
                            WHERE r.id IN (:ids)
                            """)
                    .param("ids", ids)
                    .query((rs, n) -> result.put(rs.getLong("id"), new ReservationRow(
                            rs.getObject("public_id", UUID.class), rs.getString("resource_name"),
                            rs.getTimestamp("starts_at").toInstant(), rs.getTimestamp("ends_at").toInstant(),
                            rs.getBoolean("item"), rs.getBoolean("return_record_enabled"),
                            new ClubRow(rs.getObject("club_public_id", UUID.class), rs.getString("club_name"),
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

    private Map<Long, PostRow> posts(Set<Long> ids) {
        Map<Long, PostRow> result = new HashMap<>();
        if (!ids.isEmpty()) {
            jdbc.sql("""
                            SELECT p.id, p.public_id, p.club_id, p.title, p.deleted_at IS NOT NULL AS post_deleted,
                                   c.public_id AS club_public_id, c.name AS club_name, c.deleted_at IS NOT NULL AS deleted
                            FROM posts p
                            JOIN clubs c ON c.id = p.club_id
                            WHERE p.id IN (:ids)
                            """)
                    .param("ids", ids)
                    .query((rs, n) -> result.put(rs.getLong("id"), new PostRow(
                            rs.getObject("public_id", UUID.class), rs.getLong("club_id"), rs.getString("title"),
                            rs.getBoolean("post_deleted"), new ClubRow(rs.getObject("club_public_id", UUID.class),
                            rs.getString("club_name"), rs.getBoolean("deleted")))))
                    .list();
        }
        return result;
    }

    private Map<Long, ReviewRow> reviews(Set<Long> ids) {
        Map<Long, ReviewRow> result = new HashMap<>();
        if (!ids.isEmpty()) {
            jdbc.sql("""
                            SELECT r.id, r.kind, r.reject_reason, e.public_id AS event_public_id, e.title,
                                   e.deleted_at IS NOT NULL AS event_deleted,
                                   c.public_id AS club_public_id, c.name AS club_name, c.deleted_at IS NOT NULL AS deleted
                            FROM event_revisions r
                            JOIN events e ON e.id = r.event_id
                            LEFT JOIN clubs c ON c.id = e.host_club_id
                            WHERE r.id IN (:ids)
                            """)
                    .param("ids", ids)
                    .query((rs, n) -> {
                        UUID clubId = rs.getObject("club_public_id", UUID.class);
                        return result.put(rs.getLong("id"), new ReviewRow(rs.getObject("event_public_id", UUID.class),
                                rs.getString("title"), "CHANGE".equals(rs.getString("kind")),
                                rs.getString("reject_reason"), rs.getBoolean("event_deleted"),
                                clubId == null ? null : new ClubRow(clubId, rs.getString("club_name"),
                                        rs.getBoolean("deleted"))));
                    })
                    .list();
        }
        return result;
    }

    private Map<Long, EventRow> events(Set<Long> ids) {
        Map<Long, EventRow> result = new HashMap<>();
        if (!ids.isEmpty()) {
            jdbc.sql("""
                            SELECT e.id, e.public_id, e.title, e.deleted_at IS NOT NULL AS event_deleted,
                                   c.public_id AS club_public_id, c.name AS club_name, c.deleted_at IS NOT NULL AS deleted
                            FROM events e
                            LEFT JOIN clubs c ON c.id = e.host_club_id
                            WHERE e.id IN (:ids)
                            """)
                    .param("ids", ids)
                    .query((rs, n) -> {
                        UUID clubId = rs.getObject("club_public_id", UUID.class);
                        return result.put(rs.getLong("id"), new EventRow(rs.getObject("public_id", UUID.class),
                                rs.getString("title"), rs.getBoolean("event_deleted"),
                                clubId == null ? null : new ClubRow(clubId, rs.getString("club_name"),
                                        rs.getBoolean("deleted"))));
                    })
                    .list();
        }
        return result;
    }

    private Map<Long, String> reports(Set<Long> ids) {
        Map<Long, String> result = new HashMap<>();
        if (!ids.isEmpty()) {
            jdbc.sql("SELECT id, target_type FROM reports WHERE id IN (:ids)")
                    .param("ids", ids)
                    .query((rs, n) -> result.put(rs.getLong("id"), rs.getString("target_type")))
                    .list();
        }
        return result;
    }

    /** 글 알림의 행위자 동아리 닉네임. 키 "{동아리 내부 ID}:{회원 내부 ID}", 동아리 닉네임이 없으면 빠진다 (→ 전역) */
    private Map<String, String> clubNicknames(Collection<Source> sources, Map<Long, PostRow> posts) {
        Set<Long> clubs = new HashSet<>();
        Set<Long> users = new HashSet<>();
        for (Source source : sources) {
            PostRow p = source.targetKind() == NotificationTarget.Kind.POST ? posts.get(source.targetId()) : null;
            if (p != null && source.actorUserId() != null) {
                clubs.add(p.clubId());
                users.add(source.actorUserId());
            }
        }
        Map<String, String> result = new HashMap<>();
        if (!clubs.isEmpty()) {
            jdbc.sql("""
                            SELECT club_id, user_id, nickname FROM club_memberships
                            WHERE club_id IN (:clubs) AND user_id IN (:users) AND nickname IS NOT NULL
                            """)
                    .param("clubs", clubs)
                    .param("users", users)
                    .query((rs, n) -> result.put(rs.getLong("club_id") + ":" + rs.getLong("user_id"),
                            rs.getString("nickname")))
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

    private record NoticeRow(UUID publicId, String title, boolean removed) {
    }

    private record ClubRow(UUID publicId, String name, boolean deleted) {

        NotificationClub ref() {
            return new NotificationClub(publicId, name);
        }
    }

    private record ReservationRow(UUID publicId, String resourceName, Instant startsAt, Instant endsAt, boolean item,
            boolean returnRecord, ClubRow club) {
    }

    private record RecurrenceRow(UUID publicId, String name, ClubRow club) {
    }

    private record ReviewRow(UUID eventPublicId, String title, boolean change, @Nullable String rejectReason,
            boolean deleted, @Nullable ClubRow club) {
    }

    private record EventRow(UUID publicId, String title, boolean deleted, @Nullable ClubRow club) {
    }

    private record PostRow(UUID publicId, long clubId, String title, boolean deleted, ClubRow club) {
    }

    private static String names(Enum<?>[] values) {
        return Stream.of(values).map(v -> "'" + v.name() + "'").collect(Collectors.joining(", "));
    }
}
