package scene.user;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import scene.photo.PhotoService;
import scene.report.ReportTargetType;
import scene.report.ReportableContent;

/**
 * 신고된 회원. 부원 목록에서 신고하면 그 동아리 프로필도 함께 본다. 실명은 사본에 넣지 않는다.
 * 지우면 닉네임을 임시 닉네임으로 바꾸고 소개 · 사진 · 동아리별 프로필을 모두 비운다.
 */
@Component
class UserReports implements ReportableContent {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcClient jdbc;
    private final UserRepository users;
    private final PhotoService photos;

    UserReports(JdbcClient jdbc, UserRepository users, PhotoService photos) {
        this.jdbc = jdbc;
        this.users = users;
        this.photos = photos;
    }

    @Override
    public ReportTargetType type() {
        return ReportTargetType.USER;
    }

    /** 동아리를 함께 보내면 둘 다 그 동아리 활동 부원이어야 한다 */
    @Override
    public Optional<Found> find(UUID targetId, long viewerId, @Nullable UUID clubId) {
        if (clubId == null) {
            return jdbc.sql("SELECT id FROM users WHERE public_id = :target AND status <> 'WITHDRAWN'")
                    .param("target", targetId)
                    .query((rs, n) -> new Found(rs.getLong("id"), null))
                    .optional();
        }
        return jdbc.sql("""
                        SELECT u.id, c.id AS club_id FROM users u
                        JOIN clubs c ON c.public_id = :club AND c.deleted_at IS NULL
                        JOIN club_memberships m ON m.club_id = c.id AND m.user_id = u.id AND m.status = 'ACTIVE'
                        JOIN club_memberships me ON me.club_id = c.id AND me.user_id = :viewer AND me.status = 'ACTIVE'
                        WHERE u.public_id = :target AND u.status <> 'WITHDRAWN'
                        """)
                .param("club", clubId)
                .param("viewer", viewerId)
                .param("target", targetId)
                .query((rs, n) -> new Found(rs.getLong("id"), rs.getLong("club_id")))
                .optional();
    }

    @Override
    public Optional<Content> current(long id, @Nullable Long clubId) {
        return jdbc.sql("""
                        SELECT u.id, u.nickname, u.bio, u.profile_photo_id, m.nickname AS club_nickname, m.bio AS club_bio,
                               m.profile_photo_id AS club_photo_id
                        FROM users u LEFT JOIN club_memberships m ON m.user_id = u.id AND m.club_id = :club
                        WHERE u.id = :id AND u.status <> 'WITHDRAWN'
                        """)
                .param("club", clubId)
                .param("id", id)
                .query((rs, n) -> new Content(rs.getLong("id"),
                        Content.lines(rs.getString("nickname"), rs.getString("bio"), rs.getString("club_nickname"),
                                rs.getString("club_bio")),
                        Stream.of(rs.getObject("profile_photo_id", Long.class), rs.getObject("club_photo_id", Long.class))
                                .filter(Objects::nonNull).toList()))
                .optional();
    }

    @Override
    public void lockBeforeMember(long id) {
        jdbc.sql("SELECT id FROM club_memberships WHERE user_id = :user ORDER BY club_id FOR UPDATE")
                .param("user", id)
                .query(Long.class)
                .list();
    }

    /** 닉네임 바꾼 때를 비워 30일을 기다리지 않고 바로 새로 정할 수 있게 한다 */
    @Override
    public void remove(long id, long adminId, Instant now) {
        photos.discardProfilePhotos(id);
        jdbc.sql("""
                        UPDATE users SET nickname = :nickname, nickname_changed_at = NULL, bio = NULL,
                                         profile_photo_id = NULL, updated_at = :now
                        WHERE id = :id AND status <> 'WITHDRAWN'
                        """)
                .param("nickname", temporaryNickname())
                .param("now", Timestamp.from(now))
                .param("id", id)
                .update();
        jdbc.sql("UPDATE club_memberships SET nickname = NULL, bio = NULL, profile_photo_id = NULL WHERE user_id = :id")
                .param("id", id)
                .update();
    }

    private String temporaryNickname() {
        String nickname;
        do {
            nickname = "회원%08d".formatted(RANDOM.nextInt(100_000_000));
        } while (users.existsByNicknameIgnoringCase(nickname));
        return nickname;
    }
}
