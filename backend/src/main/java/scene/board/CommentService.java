package scene.board;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.block.UserBlocks;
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
    private final UserBlocks blocks;
    private final Clock clock;

    CommentService(BoardStore store, BoardQueries queries, JdbcClient jdbc, NotificationWriter notifications,
            UserBlocks blocks, Clock clock) {
        this.store = store;
        this.queries = queries;
        this.jdbc = jdbc;
        this.notifications = notifications;
        this.blocks = blocks;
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
        BoardStore.SharedPost post = store.sharePost(club, postId);
        BoardStore.LockedComment parent = null;
        if (parentId != null) {
            parent = store.lockComment(post.id(), parentId, true);
            if (parent.parentId() != null) {
                throw new SceneException(ErrorCode.REPLY_DEPTH);
            }
        }
        // 나를 차단한 사람의 글 · 댓글에는 달 수 없다. 공지는 운영 정보라 괜찮다. 차단됐다고 알리지 않는다
        Set<Long> authors = new HashSet<>();
        if (!post.notice()) {
            authors.add(post.authorId());
        }
        if (parent != null) {
            authors.add(parent.authorId());
        }
        if (!blocks.blockersOf(userId, authors).isEmpty()) {
            throw new SceneException(ErrorCode.COMMENT_NOT_ALLOWED);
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
                .param("post", post.id())
                .param("parent", parent == null ? null : parent.id())
                .param("author", userId)
                .param("body", body)
                .param("now", Timestamp.from(now))
                .query((rs, n) -> new Created(rs.getLong("id"), rs.getObject("public_id", UUID.class)))
                .single();

        long postAuthor = post.authorId();
        NotificationTarget target = NotificationTarget.post(post.id());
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

    /** 작성자 · 게시글 관리 권한자 (공지에 달린 댓글도). 지운 사람을 남긴다 (알림 없음, 진 12/13) */
    @RequiresClubMember
    @Transactional
    public void delete(UUID clubId, long userId, UUID postId, UUID commentId) {
        long club = store.lockClub(clubId, false);
        BoardStore.Writer writer = store.writer(club, userId);
        long post = store.sharePost(club, postId).id();
        BoardStore.LockedComment comment = store.lockComment(post, commentId, false);
        if (comment.authorId() != userId) {
            writer.require(ClubPermission.POST_MANAGE);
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
