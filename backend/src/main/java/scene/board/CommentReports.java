package scene.board;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import scene.report.ReportTargetType;
import scene.report.ReportableContent;

/** 신고된 동아리 댓글. 그 동아리 부원만 신고한다 */
@Component
class CommentReports implements ReportableContent {

    private final JdbcClient jdbc;

    CommentReports(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public ReportTargetType type() {
        return ReportTargetType.POST_COMMENT;
    }

    @Override
    public Optional<Found> find(UUID targetId, long viewerId, @Nullable UUID clubId) {
        return jdbc.sql("""
                        SELECT pc.id, pc.club_id FROM post_comments pc
                        JOIN posts p ON p.id = pc.post_id AND p.deleted_at IS NULL
                        JOIN clubs c ON c.id = pc.club_id AND c.deleted_at IS NULL
                        JOIN club_memberships m ON m.club_id = pc.club_id AND m.user_id = :viewer AND m.status = 'ACTIVE'
                        WHERE pc.public_id = :comment AND pc.deleted_at IS NULL
                        """)
                .param("viewer", viewerId)
                .param("comment", targetId)
                .query((rs, n) -> new Found(rs.getLong("id"), rs.getLong("club_id")))
                .optional();
    }

    @Override
    public Optional<Content> current(long id, @Nullable Long clubId) {
        return jdbc.sql("SELECT author_user_id, body FROM post_comments WHERE id = :id AND deleted_at IS NULL")
                .param("id", id)
                .query((rs, n) -> new Content(rs.getLong("author_user_id"), rs.getString("body"), List.of()))
                .optional();
    }

    @Override
    public void remove(long id, long adminId, Instant now) {
        jdbc.sql("UPDATE post_comments SET deleted_at = :now, deleted_by_user_id = :admin WHERE id = :id AND deleted_at IS NULL")
                .param("now", Timestamp.from(now))
                .param("admin", adminId)
                .param("id", id)
                .update();
    }
}
