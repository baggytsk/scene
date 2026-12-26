package scene.club;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import scene.photo.PhotoService;
import scene.report.ReportTargetType;
import scene.report.ReportableContent;

/** 신고된 동아리. 작성자는 지금 소유자. 지우면 소개 · 대표 사진 · 가입 질문만 비운다: 동아리를 없애면 부원 모두에게 영향이 간다 */
@Component
class ClubReports implements ReportableContent {

    private final JdbcClient jdbc;
    private final PhotoService photos;
    private final JoinQuestionService questions;

    ClubReports(JdbcClient jdbc, PhotoService photos, JoinQuestionService questions) {
        this.jdbc = jdbc;
        this.photos = photos;
        this.questions = questions;
    }

    @Override
    public ReportTargetType type() {
        return ReportTargetType.CLUB;
    }

    @Override
    public Optional<Found> find(UUID targetId, long viewerId, @Nullable UUID clubId) {
        return jdbc.sql("SELECT id FROM clubs WHERE public_id = :club AND deleted_at IS NULL")
                .param("club", targetId)
                .query((rs, n) -> new Found(rs.getLong("id"), rs.getLong("id")))
                .optional();
    }

    @Override
    public Optional<Content> current(long id, @Nullable Long clubId) {
        return jdbc.sql("""
                        SELECT owner_user_id, name, intro, cover_photo_id, join_questions::text AS join_questions
                        FROM clubs WHERE id = :id AND deleted_at IS NULL
                        """)
                .param("id", id)
                .query((rs, n) -> {
                    Long cover = rs.getObject("cover_photo_id", Long.class);
                    List<String> lines = new ArrayList<>();
                    lines.add(rs.getString("name"));
                    lines.add(rs.getString("intro"));
                    for (JoinQuestion q : questions.parse(rs.getString("join_questions"))) {
                        lines.add(q.label());
                        lines.addAll(q.options());
                    }
                    return new Content(rs.getLong("owner_user_id"), Content.lines(lines.toArray(String[]::new)),
                            cover == null ? List.of() : List.of(cover));
                })
                .optional();
    }

    @Override
    public void lockBeforeMember(long id) {
        jdbc.sql("SELECT id FROM clubs WHERE id = :id FOR NO KEY UPDATE").param("id", id).query(Long.class).single();
    }

    @Override
    public void remove(long id, long adminId, Instant now) {
        photos.discardClubCover(id);
        jdbc.sql("""
                        UPDATE clubs SET intro = NULL, cover_photo_id = NULL, join_questions = '[]', updated_at = :now
                        WHERE id = :id
                        """)
                .param("now", Timestamp.from(now))
                .param("id", id)
                .update();
    }
}
