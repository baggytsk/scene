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

/** 신고된 동아리 글 · 공지. 그 동아리 부원만 신고한다 */
@Component
class PostReports implements ReportableContent {

    private final JdbcClient jdbc;
    private final BoardStore store;

    PostReports(JdbcClient jdbc, BoardStore store) {
        this.jdbc = jdbc;
        this.store = store;
    }

    @Override
    public ReportTargetType type() {
        return ReportTargetType.POST;
    }

    @Override
    public Optional<Found> find(UUID targetId, long viewerId, @Nullable UUID clubId) {
        return jdbc.sql("""
                        SELECT p.id, p.club_id FROM posts p
                        JOIN clubs c ON c.id = p.club_id AND c.deleted_at IS NULL
                        JOIN club_memberships m ON m.club_id = p.club_id AND m.user_id = :viewer AND m.status = 'ACTIVE'
                        WHERE p.public_id = :post AND p.deleted_at IS NULL
                        """)
                .param("viewer", viewerId)
                .param("post", targetId)
                .query((rs, n) -> new Found(rs.getLong("id"), rs.getLong("club_id")))
                .optional();
    }

    @Override
    public Optional<Content> current(long id, @Nullable Long clubId) {
        return jdbc.sql("SELECT author_user_id, title, body, schedule_place FROM posts WHERE id = :id AND deleted_at IS NULL")
                .param("id", id)
                .query((rs, n) -> new Content(rs.getLong("author_user_id"),
                        Content.lines(rs.getString("title"), rs.getString("body"), rs.getString("schedule_place")),
                        store.photoIds(id)))
                .optional();
    }

    @Override
    public void remove(long id, long adminId, Instant now) {
        int removed = jdbc.sql("""
                        UPDATE posts SET deleted_at = :now, deleted_by_user_id = :admin, pinned_at = NULL, updated_at = :now
                        WHERE id = :id AND deleted_at IS NULL
                        """)
                .param("now", Timestamp.from(now))
                .param("admin", adminId)
                .param("id", id)
                .update();
        if (removed == 1) {
            store.discardPhotos(id);
        }
    }
}
