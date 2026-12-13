package scene.board;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.club.ClubPermission;
import scene.club.RequiresClubMember;
import scene.club.RequiresClubPermission;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;

/** 댓글 · 답글(한 단계) 쓰기 · 지우기 · 좋아요 (FN-5). 잠금 순서는 {@link BoardStore} */
@Service
public class CommentService {

    private final BoardStore store;
    private final BoardQueries queries;
    private final JdbcClient jdbc;
    private final NotificationWriter notifications;
    private final Clock clock;

    CommentService(BoardStore store, BoardQueries queries, JdbcClient jdbc, NotificationWriter notifications,
            Clock clock) {
        this.store = store;
        this.queries = queries;
        this.jdbc = jdbc;
        this.notifications = notifications;
        this.clock = clock;
    }

    /**
     * 답글이면 부모는 같은 글의 살아 있는 댓글이고 답글이 아니어야 한다.
     * 알림: 답글이면 부모 작성자에게 답글 알림, 글 작성자가 부모 작성자와 다르면 글 작성자에게 댓글 알림 (나 빼고)
     */
    @RequiresClubPermission(ClubPermission.POST_WRITE)
    @Transactional
    public CommentView create(UUID clubId, long userId, UUID postId, String body, @Nullable UUID parentId) {
        long club = store.lockClub(clubId, false);
        store.writer(club, userId).require(ClubPermission.POST_WRITE);
        long[] post = store.sharePost(club, postId);
        BoardStore.LockedComment parent = null;
        if (parentId != null) {
            parent = store.lockComment(post[0], parentId, true);
            if (parent.parentId() != null) {
                throw new SceneException(ErrorCode.REPLY_DEPTH);
            }
        }
        Instant now = clock.instant();
        record Created(long id, UUID publicId) {
        }
        Created created = jdbc.sql("""
                        INSERT INTO post_comments (club_id, post_id, parent_comment_id, author_user_id, body, created_at)
                        VALUES (:club, :post, :parent, :author, :body, :now)
                        RETURNING id, public_id
                        """)
                .param("club", club)
                .param("post", post[0])
                .param("parent", parent == null ? null : parent.id())
                .param("author", userId)
                .param("body", body)
                .param("now", Timestamp.from(now))
                .query((rs, n) -> new Created(rs.getLong("id"), rs.getObject("public_id", UUID.class)))
                .single();

        long postAuthor = post[1];
        NotificationTarget target = NotificationTarget.post(post[0]);
        if (parent != null && parent.authorId() != userId && store.isActiveMember(club, parent.authorId())) {
            notifications.write(List.of(parent.authorId()), NotificationType.COMMENT_REPLIED, target, created.id(),
                    userId, now);
        }
        boolean postAuthorGotReply = parent != null && parent.authorId() == postAuthor;
        if (postAuthor != userId && !postAuthorGotReply && store.isActiveMember(club, postAuthor)) {
            notifications.write(List.of(postAuthor), NotificationType.POST_COMMENTED, target, created.id(), userId,
                    now);
        }
        return queries.comment(created.id(), userId);
    }

    /** 작성자 · 공지 작성 권한자. 지운 사람을 남긴다 (알림 없음, 진 12/13) */
    @RequiresClubMember
    @Transactional
    public void delete(UUID clubId, long userId, UUID postId, UUID commentId) {
        long club = store.lockClub(clubId, false);
        BoardStore.Writer writer = store.writer(club, userId);
        long post = store.sharePost(club, postId)[0];
        BoardStore.LockedComment comment = store.lockComment(post, commentId, false);
        if (comment.authorId() != userId) {
            writer.require(ClubPermission.NOTICE_MANAGE);
        }
        jdbc.sql("UPDATE post_comments SET deleted_at = :now, deleted_by_user_id = :user WHERE id = :id")
                .param("now", Timestamp.from(clock.instant()))
                .param("user", userId)
                .param("id", comment.id())
                .update();
    }

    /** 좋아요 (뷰어 포함 부원). 멱등 */
    @RequiresClubMember
    @Transactional
    public void like(UUID clubId, long userId, UUID postId, UUID commentId) {
        long club = store.clubId(clubId);
        long comment = queries.liveCommentId(club, postId, commentId);
        jdbc.sql("""
                        INSERT INTO post_comment_likes (club_id, comment_id, user_id, created_at)
                        VALUES (:club, :comment, :user, :now)
                        ON CONFLICT DO NOTHING
                        """)
                .param("club", club)
                .param("comment", comment)
                .param("user", userId)
                .param("now", Timestamp.from(clock.instant()))
                .update();
    }

    @RequiresClubMember
    @Transactional
    public void unlike(UUID clubId, long userId, UUID postId, UUID commentId) {
        long club = store.clubId(clubId);
        long comment = queries.liveCommentId(club, postId, commentId);
        jdbc.sql("DELETE FROM post_comment_likes WHERE comment_id = :comment AND user_id = :user")
                .param("comment", comment)
                .param("user", userId)
                .update();
    }
}
