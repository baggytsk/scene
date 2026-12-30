package scene.event;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.block.UserBlocks;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.SceneAuthentication;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;

/**
 * 행사 좋아요 · 댓글 · 답글(한 단계) · 댓글 좋아요 (FN-69). 공개 · 취소된 행사에만 있다.
 * 쓰기는 행사 행을 먼저 잡는다 (13의 고치기 · 취소 · 지우기와 같은 순서).
 */
@Service
public class EventCommentService {

    private static final String COMMENT_SELECT = """
            SELECT ec.id, ec.public_id, ec.parent_comment_id, ec.body, ec.created_at, ec.by_host,
                   ec.deleted_at IS NOT NULL AS deleted,
                   {blocked} AS blocked,
                   CASE WHEN u.status IN ('ACTIVE', 'SUSPENDED') THEN u.public_id END AS author_public_id,
                   CASE WHEN u.status IN ('ACTIVE', 'SUSPENDED') THEN u.nickname END AS author_nickname,
                   (SELECT count(*) FROM event_comment_likes l WHERE l.comment_id = ec.id) AS like_count,
                   EXISTS (SELECT 1 FROM event_comment_likes l WHERE l.comment_id = ec.id AND l.user_id = :viewer)
                       AS liked
            FROM event_comments ec
            JOIN users u ON u.id = ec.author_user_id
            """.replace("{blocked}", UserBlocks.blockedByViewer("ec.author_user_id"));

    private final JdbcClient jdbc;
    private final EventAccess access;
    private final UserBlocks blocks;
    private final NotificationWriter notifications;
    private final Clock clock;

    EventCommentService(JdbcClient jdbc, EventAccess access, UserBlocks blocks,
            NotificationWriter notifications, Clock clock) {
        this.jdbc = jdbc;
        this.access = access;
        this.blocks = blocks;
        this.notifications = notifications;
        this.clock = clock;
    }

    // ── 행사 좋아요 ──

    /** 공개 행사만 (취소 · 끝난 행사 409). 멱등 */
    @NoEventManager("로그인 회원 누구나")
    @Transactional
    public void like(UUID eventId, long userId) {
        long event = openEvent(eventId, true, true);
        jdbc.sql("""
                        INSERT INTO event_likes (event_id, user_id, created_at) VALUES (:event, :user, :now)
                        ON CONFLICT DO NOTHING
                        """)
                .param("event", event)
                .param("user", userId)
                .param("now", Timestamp.from(clock.instant()))
                .update();
    }

    /** 취소된 행사에서도 된다. 멱등 */
    @NoEventManager("로그인 회원 누구나")
    @Transactional
    public void unlike(UUID eventId, long userId) {
        long event = openEvent(eventId, false);
        jdbc.sql("DELETE FROM event_likes WHERE event_id = :event AND user_id = :user")
                .param("event", event)
                .param("user", userId)
                .update();
    }

    /** 공개 행사만 (취소된 행사 409). 멱등 */
    @NoEventManager("로그인 회원 누구나")
    @Transactional
    public void scrap(UUID eventId, long userId) {
        long event = openEvent(eventId, true);
        jdbc.sql("""
                        INSERT INTO event_scraps (event_id, user_id, created_at) VALUES (:event, :user, :now)
                        ON CONFLICT DO NOTHING
                        """)
                .param("event", event)
                .param("user", userId)
                .param("now", Timestamp.from(clock.instant()))
                .update();
    }

    /** 취소된 행사에서도 된다. 멱등 */
    @NoEventManager("로그인 회원 누구나")
    @Transactional
    public void unscrap(UUID eventId, long userId) {
        long event = openEvent(eventId, false);
        jdbc.sql("DELETE FROM event_scraps WHERE event_id = :event AND user_id = :user")
                .param("event", event)
                .param("user", userId)
                .update();
    }

    /** '내가 신청했어요'. 외부 신청인 공개 행사만 (앱 신청 · '신청 없음' · 취소된 행사 · 끝난 행사 409). 신청 마감 뒤에는 된다. 멱등 */
    @NoEventManager("로그인 회원 누구나")
    @Transactional
    public void markApplied(UUID eventId, long userId) {
        long event = openEvent(eventId, true);
        record Markable(boolean external, boolean ended) {
        }
        Markable e = jdbc.sql("""
                        SELECT apply_method = 'EXTERNAL'
                                   AND source_details -> 'applyVia' IS DISTINCT FROM '["신청 없음"]'::jsonb AS external,
                               last_ends_at <= :now AS ended
                        FROM events WHERE id = :event
                        """)
                .param("event", event)
                .param("now", Timestamp.from(clock.instant()))
                .query((rs, n) -> new Markable(rs.getBoolean("external"), rs.getBoolean("ended")))
                .single();
        if (!e.external()) {
            throw new SceneException(ErrorCode.EVENT_NOT_EXTERNAL);
        }
        if (e.ended()) {
            throw new SceneException(ErrorCode.EVENT_ENDED);
        }
        jdbc.sql("""
                        INSERT INTO event_applied_marks (event_id, user_id, created_at) VALUES (:event, :user, :now)
                        ON CONFLICT DO NOTHING
                        """)
                .param("event", event)
                .param("user", userId)
                .param("now", Timestamp.from(clock.instant()))
                .update();
    }

    /** 취소된 행사에서도 된다. 멱등 */
    @NoEventManager("로그인 회원 누구나")
    @Transactional
    public void unmarkApplied(UUID eventId, long userId) {
        long event = openEvent(eventId, false);
        jdbc.sql("DELETE FROM event_applied_marks WHERE event_id = :event AND user_id = :user")
                .param("event", event)
                .param("user", userId)
                .update();
    }

    // ── 댓글 ──

    /** 댓글 전체를 만든 순으로, 답글은 부모 밑에. 지운 댓글은 살아 있는 답글이 있을 때만 남고 본문 · 작성자를 비운다 */
    @NoEventManager("공개: 공개 · 취소 행사만")
    @Transactional(readOnly = true)
    public EventCommentView.EventComments comments(UUID eventId, @Nullable SceneAuthentication viewer) {
        long event = openEvent(eventId, false);
        record Row(long id, @Nullable Long parentId, EventCommentView view) {
        }
        List<Row> rows = jdbc.sql(COMMENT_SELECT + " WHERE ec.event_id = :event ORDER BY ec.id")
                .param("viewer", viewer == null ? 0L : viewer.userId())
                .param("event", event)
                .query((rs, n) -> new Row(rs.getLong("id"), rs.getObject("parent_comment_id", Long.class), view(rs)))
                .list();
        Map<Long, Row> tops = new LinkedHashMap<>();
        Map<Long, List<EventCommentView>> replies = new LinkedHashMap<>();
        for (Row row : rows) {
            if (row.parentId() == null) {
                tops.put(row.id(), row);
            } else if (!row.view().deleted() && !row.view().blocked()) {
                replies.computeIfAbsent(row.parentId(), k -> new ArrayList<>()).add(row.view());
            }
        }
        List<EventCommentView> result = new ArrayList<>();
        for (Row top : tops.values()) {
            List<EventCommentView> mine = replies.getOrDefault(top.id(), List.of());
            if ((top.view().deleted() || top.view().blocked()) && mine.isEmpty()) {
                continue;
            }
            EventCommentView v = top.view();
            result.add(new EventCommentView(v.commentId(), v.body(), v.author(), v.createdAt(), v.deleted(),
                    v.blocked(), v.likeCount(), v.likedByMe(), mine));
        }
        return new EventCommentView.EventComments(result);
    }

    /**
     * 공개 행사에만 (취소 · 끝난 행사 409). 답글이면 부모는 같은 행사의 살아 있는 댓글이고 답글이 아니어야 한다.
     * '주최' 표시는 지금 행사 관리자인지로 정해 저장한다.
     * 알림: 답글이면 부모 작성자에게 답글 알림, 쓴 사람이 행사 관리자가 아니면 행사 관리자에게 댓글 알림 (나 · 답글 받은 사람 빼고)
     */
    @NoEventManager("로그인 회원 누구나")
    @Transactional
    public EventCommentView create(UUID eventId, long userId, String body, @Nullable UUID parentId) {
        long event = lockEvent(eventId, true, true);
        long parentAuthor = 0;
        Long parent = null;
        if (parentId != null) {
            record Parent(long id, @Nullable Long parentId, long authorId) {
            }
            Parent p = jdbc.sql("""
                            SELECT id, parent_comment_id, author_user_id FROM event_comments
                            WHERE event_id = :event AND public_id = :comment AND deleted_at IS NULL
                            FOR SHARE
                            """)
                    .param("event", event)
                    .param("comment", parentId)
                    .query((rs, n) -> new Parent(rs.getLong("id"), rs.getObject("parent_comment_id", Long.class),
                            rs.getLong("author_user_id")))
                    .optional()
                    .orElseThrow(() -> new SceneException(ErrorCode.COMMENT_NOT_FOUND));
            if (p.parentId() != null) {
                throw new SceneException(ErrorCode.REPLY_DEPTH);
            }
            parent = p.id();
            parentAuthor = p.authorId();
        }
        Set<Long> authors = new HashSet<>(personalHost(event));
        if (parent != null) {
            authors.add(parentAuthor);
        }
        if (!blocks.blockersOf(userId, authors).isEmpty()) {
            // 차단됐다고 알리지 않는다
            throw new SceneException(ErrorCode.COMMENT_NOT_ALLOWED);
        }
        Set<Long> managers = access.managers(event);
        boolean byHost = managers.contains(userId);
        Instant now = clock.instant();
        long created = jdbc.sql("""
                        INSERT INTO event_comments (event_id, parent_comment_id, author_user_id, by_host, body, created_at)
                        VALUES (:event, :parent, :author, :byHost, :body, :now)
                        RETURNING id
                        """)
                .param("event", event)
                .param("parent", parent)
                .param("author", userId)
                .param("byHost", byHost)
                .param("body", body)
                .param("now", Timestamp.from(now))
                .query(Long.class)
                .single();

        NotificationTarget target = NotificationTarget.event(event);
        boolean replied = parent != null && parentAuthor != userId && isActive(parentAuthor);
        if (replied) {
            notifications.write(List.of(parentAuthor), NotificationType.EVENT_COMMENT_REPLIED, target, created, userId,
                    now);
        }
        if (!byHost) {
            Set<Long> hosts = new HashSet<>(managers);
            if (replied) {
                hosts.remove(parentAuthor);
            }
            if (!hosts.isEmpty()) {
                notifications.write(hosts, NotificationType.EVENT_COMMENTED, target, created, userId, now);
            }
        }
        return jdbc.sql(COMMENT_SELECT + " WHERE ec.id = :id")
                .param("viewer", userId)
                .param("id", created)
                .query((rs, n) -> view(rs))
                .single();
    }

    /** 작성자만 (진 12/17). 공개 · 취소 행사 모두 (내 글을 거둘 수 있게) */
    @NoEventManager("작성자만: 서비스가 본다")
    @Transactional
    public void delete(UUID eventId, long userId, UUID commentId) {
        long event = lockEvent(eventId, false, false);
        record Locked(long id, long authorId) {
        }
        Locked comment = jdbc.sql("""
                        SELECT id, author_user_id FROM event_comments
                        WHERE event_id = :event AND public_id = :comment AND deleted_at IS NULL
                        FOR NO KEY UPDATE
                        """)
                .param("event", event)
                .param("comment", commentId)
                .query((rs, n) -> new Locked(rs.getLong("id"), rs.getLong("author_user_id")))
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.COMMENT_NOT_FOUND));
        if (comment.authorId() != userId) {
            throw new SceneException(ErrorCode.FORBIDDEN);
        }
        jdbc.sql("UPDATE event_comments SET deleted_at = :now WHERE id = :id")
                .param("now", Timestamp.from(clock.instant()))
                .param("id", comment.id())
                .update();
    }

    /** 댓글 좋아요: 행사 좋아요와 같게 공개 행사만 (취소 · 끝난 행사 409). 멱등 */
    @NoEventManager("로그인 회원 누구나")
    @Transactional
    public void likeComment(UUID eventId, long userId, UUID commentId) {
        long comment = liveComment(openEvent(eventId, true, true), commentId);
        jdbc.sql("""
                        INSERT INTO event_comment_likes (comment_id, user_id, created_at) VALUES (:comment, :user, :now)
                        ON CONFLICT DO NOTHING
                        """)
                .param("comment", comment)
                .param("user", userId)
                .param("now", Timestamp.from(clock.instant()))
                .update();
    }

    /** 취소된 행사에서도 된다. 멱등 */
    @NoEventManager("로그인 회원 누구나")
    @Transactional
    public void unlikeComment(UUID eventId, long userId, UUID commentId) {
        long comment = liveComment(openEvent(eventId, false), commentId);
        jdbc.sql("DELETE FROM event_comment_likes WHERE comment_id = :comment AND user_id = :user")
                .param("comment", comment)
                .param("user", userId)
                .update();
    }

    // ── 도우미 ──

    /** 공개 · 취소된, 지우지 않은 행사의 내부 ID. 아니면 404. {@code publishedOnly}면 취소된 행사는 409 */
    private long openEvent(UUID eventId, boolean publishedOnly) {
        return openEvent(eventId, publishedOnly, false);
    }

    /** {@code notEnded}면 끝난 행사(마지막 종료 시각이 지남)도 409. 댓글 · 좋아요 새로 달기만 막고 읽기와 거두기는 연다 */
    private long openEvent(UUID eventId, boolean publishedOnly, boolean notEnded) {
        return check(jdbc.sql("""
                        SELECT id, status, last_ends_at <= :now AS ended
                        FROM events WHERE public_id = :event AND deleted_at IS NULL
                        """)
                .param("event", eventId)
                .param("now", Timestamp.from(clock.instant()))
                .query((rs, n) -> new EventRef(rs.getLong("id"), EventStatus.valueOf(rs.getString("status")),
                        rs.getBoolean("ended")))
                .optional(), publishedOnly, notEnded);
    }

    /** {@link #openEvent}와 같은 판정을 행사 행 {@code FOR SHARE}로 (취소 · 지우기의 {@code FOR UPDATE}와 겹침) */
    private long lockEvent(UUID eventId, boolean publishedOnly, boolean notEnded) {
        return check(jdbc.sql("""
                        SELECT id, status, last_ends_at <= :now AS ended
                        FROM events WHERE public_id = :event AND deleted_at IS NULL FOR SHARE
                        """)
                .param("event", eventId)
                .param("now", Timestamp.from(clock.instant()))
                .query((rs, n) -> new EventRef(rs.getLong("id"), EventStatus.valueOf(rs.getString("status")),
                        rs.getBoolean("ended")))
                .optional(), publishedOnly, notEnded);
    }

    private record EventRef(long id, EventStatus status, boolean ended) {
    }

    private static long check(Optional<EventRef> found, boolean publishedOnly, boolean notEnded) {
        EventRef e = found.filter(r -> r.status() == EventStatus.PUBLISHED || r.status() == EventStatus.CANCELED)
                .orElseThrow(() -> new SceneException(ErrorCode.EVENT_NOT_FOUND));
        if (publishedOnly && e.status() == EventStatus.CANCELED) {
            throw new SceneException(ErrorCode.EVENT_CANCELED);
        }
        if (notEnded && e.ended()) {
            throw new SceneException(ErrorCode.EVENT_ENDED);
        }
        return e.id();
    }

    private long liveComment(long eventId, UUID commentId) {
        return jdbc.sql("SELECT id FROM event_comments WHERE event_id = :event AND public_id = :comment AND deleted_at IS NULL")
                .param("event", eventId)
                .param("comment", commentId)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.COMMENT_NOT_FOUND));
    }

    /** 개인이 연 행사면 연 사람 (동아리 행사 · 모은 행사는 빈 목록) */
    private List<Long> personalHost(long eventId) {
        return jdbc.sql("SELECT created_by_user_id FROM events WHERE id = :event AND host_club_id IS NULL AND host_name IS NULL")
                .param("event", eventId)
                .query(Long.class)
                .list();
    }

    private boolean isActive(long userId) {
        return jdbc.sql("SELECT status = 'ACTIVE' FROM users WHERE id = :user")
                .param("user", userId)
                .query(Boolean.class)
                .single();
    }

    private static EventCommentView view(ResultSet rs) throws SQLException {
        boolean deleted = rs.getBoolean("deleted");
        boolean blocked = rs.getBoolean("blocked");
        boolean hidden = deleted || blocked;
        UUID authorId = rs.getObject("author_public_id", UUID.class);
        EventCommentView.Author author = hidden ? null
                : new EventCommentView.Author(authorId, rs.getString("author_nickname"), rs.getBoolean("by_host"));
        return new EventCommentView(rs.getObject("public_id", UUID.class), hidden ? null : rs.getString("body"),
                author, rs.getTimestamp("created_at").toInstant(), deleted, blocked, rs.getLong("like_count"),
                rs.getBoolean("liked"), List.of());
    }
}
