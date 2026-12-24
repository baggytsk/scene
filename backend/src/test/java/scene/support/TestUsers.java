package scene.support;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import scene.user.UserStatus;

/**
 * 테스트 회원을 만들어 커밋한다. API 테스트는 롤백하지 않으므로 {@link TruncateTables}와 함께 쓴다.
 */
public final class TestUsers {

    private static final SecureRandom RANDOM = new SecureRandom();

    private TestUsers() {
    }

    /** 닉네임은 테스트마다 다르게, 탈퇴 완료는 개인 정보 없이. 공개 ID를 돌려준다 */
    public static UUID create(JdbcTemplate jdbc, TransactionTemplate tx, UserStatus status) {
        String nickname = status == UserStatus.WITHDRAWN ? null : "t" + UUID.randomUUID().toString().substring(0, 8);
        return tx.execute(s -> jdbc.queryForObject(
                "INSERT INTO users (status, nickname, withdrawal_requested_at) VALUES (?, ?, ?) RETURNING public_id",
                UUID.class, status.name(), nickname,
                status == UserStatus.WITHDRAWAL_PENDING ? Timestamp.from(Instant.now()) : null));
    }

    /**
     * 회원 + 살아 있는 로그인 세션. 회원 상태 필터는 세션까지 확인하므로 토큰을 흉내 내는 테스트는 이것을 쓴다.
     * Refresh 해시는 아무 값이다 (refresh를 부를 테스트는 {@link TestTokens}로 진짜 토큰을 받는다).
     */
    public static TestLogin login(JdbcTemplate jdbc, TransactionTemplate tx, UserStatus status) {
        UUID user = create(jdbc, tx, status);
        byte[] hash = new byte[32];
        RANDOM.nextBytes(hash);
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        UUID session = tx.execute(s -> jdbc.queryForObject("""
                        INSERT INTO login_sessions (user_id, client, refresh_hash, refreshed_at, refresh_expires_at, expires_at)
                        SELECT id, 'APP', ?, ?, ?, ? FROM users WHERE public_id = ?
                        RETURNING public_id
                        """, UUID.class, hash, Timestamp.from(now),
                Timestamp.from(now.plus(14, ChronoUnit.DAYS)),
                Timestamp.from(now.plus(90, ChronoUnit.DAYS)), user));
        return new TestLogin(user, session);
    }

    /** 회원과 그 로그인 세션의 공개 ID */
    public record TestLogin(UUID userPublicId, UUID sessionPublicId) {
    }
}
