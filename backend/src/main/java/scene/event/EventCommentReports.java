package scene.event;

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

/** 신고된 행사 댓글. 누구나 볼 수 있는 행사의 댓글이라 로그인 회원이면 신고한다 */
@Component
class EventCommentReports implements ReportableContent {

    private final JdbcClient jdbc;

    EventCommentReports(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public ReportTargetType type() {
        return ReportTargetType.EVENT_COMMENT;
    }

    @Override
    public Optional<Found> find(UUID targetId, long viewerId, @Nullable UUID clubId) {
        return jdbc.sql("""
                        SELECT ec.id FROM event_comments ec
                        JOIN events e ON e.id = ec.event_id AND e.deleted_at IS NULL AND e.status IN ('PUBLISHED', 'CANCELED')
                        WHERE ec.public_id = :comment AND ec.deleted_at IS NULL
                        """)
                .param("comment", targetId)
                .query((rs, n) -> new Found(rs.getLong("id"), null))
                .optional();
    }

    @Override
    public Optional<Content> current(long id, @Nullable Long clubId) {
        return jdbc.sql("SELECT author_user_id, body FROM event_comments WHERE id = :id AND deleted_at IS NULL")
                .param("id", id)
                .query((rs, n) -> new Content(rs.getLong("author_user_id"), rs.getString("body"), List.of()))
                .optional();
    }

    @Override
    public void remove(long id, long adminId, Instant now) {
        jdbc.sql("UPDATE event_comments SET deleted_at = :now WHERE id = :id AND deleted_at IS NULL")
                .param("now", Timestamp.from(now))
                .param("id", id)
                .update();
    }
}
