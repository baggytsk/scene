package scene.board;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import scene.block.UserBlocks;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;

/** 댓글 읽기. 권한은 부르는 서비스가 본다 */
@Component
class BoardQueries {

    private static final String COMMENT_SELECT = """
            SELECT pc.id, pc.public_id, pc.parent_comment_id, pc.body, pc.created_at,
                   pc.deleted_at IS NOT NULL AS deleted,
                   {blocked} AS blocked,
                   m.status = 'ACTIVE' AND u.status IN ('ACTIVE', 'SUSPENDED') AS author_active,
                   u.public_id AS author_public_id, coalesce(m.nickname, u.nickname) AS author_nickname,
                   r.name AS author_role,
                   (SELECT count(*) FROM post_comment_likes l WHERE l.comment_id = pc.id) AS like_count,
                   EXISTS (SELECT 1 FROM post_comment_likes l WHERE l.comment_id = pc.id AND l.user_id = :viewer)
                       AS liked
            FROM post_comments pc
            JOIN club_memberships m ON m.club_id = pc.club_id AND m.user_id = pc.author_user_id
            JOIN users u ON u.id = pc.author_user_id
            LEFT JOIN club_roles r ON r.id = m.role_id
            """.replace("{blocked}", UserBlocks.blockedByViewer("pc.author_user_id"));

    private final JdbcClient jdbc;

    BoardQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private record Row(long id, @Nullable Long parentId, CommentView view) {
    }

    /**
     * 글의 댓글 전체를 만든 순으로, 답글은 부모 밑에. 지운 댓글은 살아 있는 답글이 있는 댓글만 남기고
     * 본문 · 작성자를 비운다. 지운 답글은 빠진다
     */
    List<CommentView> comments(long postId, long viewer) {
        List<Row> rows = jdbc.sql(COMMENT_SELECT + " WHERE pc.post_id = :post ORDER BY pc.id")
                .param("viewer", viewer)
                .param("post", postId)
                .query((rs, n) -> new Row(rs.getLong("id"), rs.getObject("parent_comment_id", Long.class), view(rs)))
                .list();
        Map<Long, Row> tops = new LinkedHashMap<>();
        Map<Long, List<CommentView>> replies = new LinkedHashMap<>();
        for (Row row : rows) {
            if (row.parentId() == null) {
                tops.put(row.id(), row);
            } else if (!row.view().deleted() && !row.view().blocked()) {
                replies.computeIfAbsent(row.parentId(), k -> new ArrayList<>()).add(row.view());
            }
        }
        List<CommentView> result = new ArrayList<>();
        for (Row top : tops.values()) {
            List<CommentView> mine = replies.getOrDefault(top.id(), List.of());
            if ((top.view().deleted() || top.view().blocked()) && mine.isEmpty()) {
                continue;
            }
            CommentView v = top.view();
            result.add(new CommentView(v.commentId(), v.body(), v.author(), v.createdAt(), v.deleted(),
                    v.blocked(), v.likeCount(), v.likedByMe(), mine));
        }
        return result;
    }

    /** 방금 쓴 댓글 하나 (답글 없음) */
    CommentView comment(long commentId, long viewer) {
        return jdbc.sql(COMMENT_SELECT + " WHERE pc.id = :id")
                .param("viewer", viewer)
                .param("id", commentId)
                .query((rs, n) -> view(rs))
                .single();
    }

    /** 살아 있는 글의 살아 있는 댓글 내부 ID. 없으면 404 */
    long liveCommentId(long clubId, UUID postPublicId, UUID commentPublicId) {
        return jdbc.sql("""
                        SELECT pc.id FROM post_comments pc JOIN posts p ON p.id = pc.post_id
                        WHERE p.club_id = :club AND p.public_id = :post AND p.deleted_at IS NULL
                          AND pc.public_id = :comment AND pc.deleted_at IS NULL
                        """)
                .param("club", clubId)
                .param("post", postPublicId)
                .param("comment", commentPublicId)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.COMMENT_NOT_FOUND));
    }

    private static CommentView view(ResultSet rs) throws SQLException {
        boolean deleted = rs.getBoolean("deleted");
        boolean blocked = rs.getBoolean("blocked");
        boolean hidden = deleted || blocked;
        return new CommentView(rs.getObject("public_id", UUID.class), hidden ? null : rs.getString("body"),
                hidden ? null : BoardStore.author(rs), rs.getTimestamp("created_at").toInstant(), deleted, blocked,
                rs.getLong("like_count"), rs.getBoolean("liked"), List.of());
    }
}
