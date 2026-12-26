package scene.event;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.RequiresServiceAdmin;
import scene.common.web.IdCursor;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;

/**
 * 행사 검수 (FN-51). 서비스 관리자가 본 판으로만 처리하고, 두 사람이 동시에 처리하면 먼저 한 것만 반영한다.
 * 순서: 회차 찾기 → 행사 행 {@code FOR UPDATE}(고치기와 같은 순서) → 회차 다시 읽어 판정 → 조건부 UPDATE → 반영 · 알림
 */
@Service
public class EventReviewService {

    static final int PAGE = 20;

    private final JdbcClient jdbc;
    private final EventStore store;
    private final NotificationWriter notifications;
    private final EventApplicationStore applications;
    private final EventCreation creation;
    private final Clock clock;

    EventReviewService(JdbcClient jdbc, EventStore store, NotificationWriter notifications,
            EventApplicationStore applications, EventCreation creation, Clock clock) {
        this.applications = applications;
        this.jdbc = jdbc;
        this.store = store;
        this.notifications = notifications;
        this.creation = creation;
        this.clock = clock;
    }

    public enum Filter {
        /** 검수 대기, 오래된 순 */
        PENDING,
        /** 처리한 것 (승인 · 반려), 최근 순 */
        DONE
    }

    /**
     * 검수 목록 항목. {@code NEW}는 내용을 싣지 않는다: 관리자는 행사 상세를 열어 보고 그 상세의 판을 보낸다.
     * @param ended 행사가 끝나 승인할 수 없음 (반려로 닫는다)
     */
    public record ReviewItem(UUID reviewId, RevisionKind kind, RevisionStatus status, int version, Instant submittedAt,
            boolean ended, ReviewEvent event, @Nullable Change change, @Nullable Reviewer reviewer,
            @Nullable Instant reviewedAt, @Nullable String rejectReason) {
    }

    /** 수정본의 바뀌기 전(지금 공개본) · 뒤. 검수 대기 수정본에만 싣는다 (처리 뒤에는 공개본이 이미 바뀌어 '전'이 없음) */
    public record Change(EventFields before, EventFields after) {
    }

    public record ReviewEvent(UUID eventId, String title, OldEventKind kind, Instant startsAt, EventDetail.Host host) {
    }

    /** 처리한 서비스 관리자 (닉네임만) */
    public record Reviewer(@Nullable String nickname) {
    }

    public record ReviewPage(List<ReviewItem> items, @Nullable String nextCursor) {
    }

    /** 검수를 기다리는 건수 ({@link #list}의 기다림과 같은 조건) */
    @RequiresServiceAdmin
    @Transactional(readOnly = true)
    public int pendingCount() {
        return jdbc.sql("SELECT count(*) FROM event_revisions r JOIN events e ON e.id = r.event_id WHERE r.status = 'REVIEW' AND e.deleted_at IS NULL")
                .query(Integer.class)
                .single();
    }

    @RequiresServiceAdmin
    @Transactional(readOnly = true)
    public ReviewPage list(Filter filter, @Nullable String cursor) {
        Instant now = clock.instant();
        String where = filter == Filter.PENDING
                ? "r.status = 'REVIEW' AND e.deleted_at IS NULL" + (cursor == null ? "" : " AND r.id > :cursor")
                : "r.reviewed_at IS NOT NULL" + (cursor == null ? "" : " AND r.id < :cursor");
        String order = filter == Filter.PENDING ? "r.id" : "r.id DESC";
        JdbcClient.StatementSpec statement = jdbc.sql("""
                        SELECT r.id, r.public_id, r.kind, r.status, r.version, r.created_at, r.reviewed_at,
                               r.reject_reason, rv.nickname AS reviewer_nickname, r.reviewed_by_user_id,
                               e.public_id AS event_public_id, e.title, e.kind AS event_kind,
                               c.public_id AS club_public_id, c.name AS club_name, cu.nickname AS creator_nickname,
                               cu.status AS creator_status,
                               e.starts_at AS e_starts_at, e.ends_at AS e_ends_at, e.region AS e_region,
                               e.place_name AS e_place_name, e.address AS e_address, e.apply_method AS e_apply_method,
                               e.onsite_also AS e_onsite_also, e.external_url AS e_external_url, e.last_ends_at,
                               r.starts_at AS c_starts_at, r.ends_at AS c_ends_at, r.region AS c_region,
                               r.place_name AS c_place_name, r.address AS c_address, r.apply_method AS c_apply_method,
                               r.onsite_also AS c_onsite_also, r.external_url AS c_external_url
                        FROM event_revisions r
                        JOIN events e ON e.id = r.event_id
                        JOIN users cu ON cu.id = e.created_by_user_id
                        LEFT JOIN clubs c ON c.id = e.host_club_id
                        LEFT JOIN users rv ON rv.id = r.reviewed_by_user_id
                        WHERE %s
                        ORDER BY %s
                        LIMIT :limit
                        """.formatted(where, order))
                .param("limit", PAGE + 1);
        if (cursor != null) {
            statement = statement.param("cursor", IdCursor.decode(cursor));
        }
        Map<UUID, Long> ids = new HashMap<>();
        List<ReviewItem> items = statement.query((rs, n) -> {
            UUID clubId = rs.getObject("club_public_id", UUID.class);
            String creator = List.of("ACTIVE", "SUSPENDED").contains(rs.getString("creator_status"))
                    ? rs.getString("creator_nickname") : null;
            EventDetail.Host host = clubId != null
                    ? new EventDetail.Host(new EventDetail.HostClub(clubId, rs.getString("club_name")), null)
                    : new EventDetail.Host(null, creator);
            rs.getLong("reviewed_by_user_id");
            Reviewer reviewer = rs.wasNull() ? null : new Reviewer(rs.getString("reviewer_nickname"));
            UUID reviewId = rs.getObject("public_id", UUID.class);
            ids.put(reviewId, rs.getLong("id"));
            RevisionKind kind = RevisionKind.valueOf(rs.getString("kind"));
            RevisionStatus status = RevisionStatus.valueOf(rs.getString("status"));
            EventFields published = EventStore.fields(rs, "e_");
            Change change = kind == RevisionKind.CHANGE && status == RevisionStatus.REVIEW
                    ? new Change(published, EventStore.fields(rs, "c_")) : null;
            return new ReviewItem(reviewId, kind, status, rs.getInt("version"),
                    EventStore.instant(rs, "created_at"), !EventStore.instant(rs, "last_ends_at").isAfter(now),
                    new ReviewEvent(rs.getObject("event_public_id", UUID.class), rs.getString("title"),
                            OldEventKind.valueOf(rs.getString("event_kind")), published.startsAt(), host),
                    change, reviewer, EventStore.nullableInstant(rs, "reviewed_at"), rs.getString("reject_reason"));
        }).list();
        if (items.size() <= PAGE) {
            return new ReviewPage(items, null);
        }
        List<ReviewItem> page = items.subList(0, PAGE);
        return new ReviewPage(List.copyOf(page), IdCursor.encode(ids.get(page.getLast().reviewId())));
    }

    /** 승인: 새 행사는 공개, 수정본은 8칸을 공개본에 덮어씀. {@code version}은 관리자가 본 회차 판 */
    @RequiresServiceAdmin
    @Transactional
    public void approve(UUID reviewId, long adminId, int version) {
        decide(reviewId, adminId, version, null);
    }

    /** 반려: 사유 필수 (요청 검증). 공개본은 그대로 */
    @RequiresServiceAdmin
    @Transactional
    public void reject(UUID reviewId, long adminId, int version, String reason) {
        decide(reviewId, adminId, version, reason);
    }

    private void decide(UUID reviewId, long adminId, int seen, @Nullable String rejectReason) {
        Instant now = clock.instant();
        long eventId = jdbc.sql("SELECT event_id FROM event_revisions WHERE public_id = :review")
                .param("review", reviewId)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.REVIEW_NOT_FOUND));
        EventStore.Row event = store.lock(eventId);
        Revision revision = jdbc.sql("""
                        SELECT r.id, r.kind, r.status, r.version, r.submitted_by_user_id, r.reviewed_at,
                               r.reviewed_by_user_id, u.nickname AS reviewer_nickname, %s
                        FROM event_revisions r LEFT JOIN users u ON u.id = r.reviewed_by_user_id
                        WHERE r.public_id = :review
                        """.formatted(EventStore.CHANGE_COLUMNS))
                .param("review", reviewId)
                .query((rs, n) -> {
                    RevisionKind kind = RevisionKind.valueOf(rs.getString("kind"));
                    return new Revision(rs.getLong("id"), kind, RevisionStatus.valueOf(rs.getString("status")),
                            rs.getInt("version"), rs.getLong("submitted_by_user_id"),
                            EventStore.nullableInstant(rs, "reviewed_at"),
                            rs.getObject("reviewed_by_user_id") == null ? null : rs.getString("reviewer_nickname"),
                            kind == RevisionKind.CHANGE ? EventStore.changeFields(rs) : null);
                })
                .single();
        if (revision.status() != RevisionStatus.REVIEW) {
            Map<String, Object> done = new HashMap<>();
            done.put("result", revision.status().name());
            if (revision.reviewedAt() != null) {
                done.put("reviewedAt", revision.reviewedAt().toString());
                done.put("reviewer", revision.reviewerNickname() == null ? "" : revision.reviewerNickname());
            }
            throw new SceneException(ErrorCode.REVIEW_ALREADY_DONE, done);
        }
        if (revision.version() != seen) {
            throw new SceneException(ErrorCode.REVIEW_STALE);
        }
        boolean approve = rejectReason == null;
        if (approve && revision.kind() == RevisionKind.NEW) {
            // 꺼 두기 전에 쌓인 것도 새로 공개하지 않는다. 반려는 된다
            creation.require();
        }
        if (approve && event.over(now)) {
            throw new SceneException(ErrorCode.EVENT_ENDED);
        }
        if (approve && revision.fields() != null && !revision.fields().startsAt().isAfter(now)) {
            // 수정본의 새 일시가 그새 지남: 지난 일시로 바꾸지 않는다 (FN-9). 반려로 닫는다
            throw EventService.invalid("startsAt", "수정본의 일시가 이미 지났습니다. 반려해 주세요");
        }
        if (approve && revision.fields() != null) {
            // 수정본을 낸 뒤 신청이 생겼을 수 있다
            EventService.leavesInApp(event.fields(), revision.fields(), eventId, applications);
        }
        int updated = jdbc.sql("""
                        UPDATE event_revisions
                        SET status = :status, reviewed_by_user_id = :admin, reviewed_at = :now, reject_reason = :reason,
                            updated_at = :now
                        WHERE id = :id AND status = 'REVIEW' AND version = :seen
                        """)
                .param("status", approve ? "APPROVED" : "REJECTED")
                .param("admin", adminId)
                .param("now", Timestamp.from(now))
                .param("reason", rejectReason)
                .param("id", revision.id())
                .param("seen", seen)
                .update();
        if (updated != 1) {
            throw new SceneException(ErrorCode.REVIEW_STALE);
        }
        if (revision.kind() == RevisionKind.NEW) {
            jdbc.sql("""
                            UPDATE events
                            SET status = :status, published_at = CASE WHEN :approve THEN coalesce(published_at, :now)
                                                                      ELSE published_at END,
                                version = version + 1, updated_at = :now
                            WHERE id = :id
                            """)
                    .param("status", approve ? "PUBLISHED" : "REJECTED")
                    .param("approve", approve)
                    .param("now", Timestamp.from(now))
                    .param("id", eventId)
                    .update();
        } else if (approve) {
            // 행사 행을 잠갔고, 대기 수정본이 있는 동안 8칸을 바꾸는 다른 길(관리자 직접 수정)은 회차를 닫는다
            store.applyFields(eventId, revision.fields(), now);
            EventService.notifyChanged(eventId, event.fields(), revision.fields(), applications, notifications, now);
        }
        notifications.write(store.activeUsers(List.of(event.createdBy(), revision.submittedBy()), adminId),
                approve ? NotificationType.EVENT_APPROVED : NotificationType.EVENT_REJECTED,
                NotificationTarget.eventReview(revision.id()), null, adminId, now);
    }

    private record Revision(long id, RevisionKind kind, RevisionStatus status, int version, long submittedBy,
            @Nullable Instant reviewedAt, @Nullable String reviewerNickname, @Nullable EventFields fields) {
    }
}
