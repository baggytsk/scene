package scene.common.security;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import scene.user.UserStatus;

/**
 * 요청마다 회원 상태와 그 토큰의 로그인 세션을 한 번에 읽는다 (두 공개 ID 유일 인덱스).
 * 세션이 그 회원 것이어야 행이 나온다 (다른 회원의 세션 ID를 실은 토큰은 행이 없다).
 * 서비스 트랜잭션 밖에서 읽기 한 번으로 끝나고 엔티티를 만들지 않는다. 느리다고 측정되면 그때 캐시를 둔다.
 */
@Component
public class MemberStatusReader {

    private final JdbcTemplate jdbc;

    MemberStatusReader(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Member> read(UUID userPublicId, UUID sessionPublicId) {
        return jdbc.query("""
                        SELECT u.id, u.status, s.id AS session_id, s.revoked_at, s.expires_at,
                               EXISTS (SELECT 1 FROM service_admins a WHERE a.user_id = u.id) AS service_admin
                        FROM users u JOIN login_sessions s ON s.user_id = u.id
                        WHERE u.public_id = ? AND s.public_id = ?
                        """,
                (rs, row) -> new Member(rs.getLong("id"), UserStatus.valueOf(rs.getString("status")), rs.getLong("session_id"),
                        instant(rs.getTimestamp("revoked_at")), instant(rs.getTimestamp("expires_at")),
                        rs.getBoolean("service_admin")),
                userPublicId, sessionPublicId).stream().findFirst();
    }

    private static @Nullable Instant instant(@Nullable Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    /**
     * 시각 비교는 SQL now()가 아니라 주입받은 Clock으로 한다 (테스트 시계).
     * {@code serviceAdmin}은 표에 있는지만 본다. 권한은 활동 회원일 때만 붙인다 ({@link SceneAuthentication})
     */
    public record Member(long id, UserStatus status, long sessionId, @Nullable Instant sessionRevokedAt, Instant sessionExpiresAt,
            boolean serviceAdmin) {

        public boolean sessionOpen(Instant now) {
            return sessionRevokedAt == null && now.isBefore(sessionExpiresAt);
        }
    }
}
