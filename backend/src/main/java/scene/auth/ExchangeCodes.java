package scene.auth;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import scene.user.LoginProvider;

/**
 * 앱 일회용 코드 (V4 {@code oauth_exchange_codes}). 코드 원문은 저장하지 않고 SHA-256만.
 * 꺼낼 때 {@code DELETE … RETURNING}이라 같은 코드가 동시에 와도 한쪽만 받는다.
 */
@Repository
class ExchangeCodes {

    static final Duration LIFETIME = Duration.ofMinutes(1);

    private final JdbcClient jdbc;
    private final Clock clock;

    ExchangeCodes(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** 새 코드를 만들어 돌려준다. 만료된 행도 이때 지운다 */
    @Transactional
    String create(Purpose purpose, String codeChallenge, LoginProvider provider, String providerUserId) {
        Instant now = clock.instant();
        jdbc.sql("DELETE FROM oauth_exchange_codes WHERE expires_at <= ?").param(Timestamp.from(now)).update();
        String code = Pkce.randomValue();
        jdbc.sql("""
                        INSERT INTO oauth_exchange_codes (code_hash, purpose, code_challenge, provider, provider_user_id, expires_at)
                        VALUES (?, ?, ?, ?, ?, ?)
                        """)
                .params(hash(code), purpose.name(), codeChallenge, provider.name(), providerUserId,
                        Timestamp.from(now.plus(LIFETIME)))
                .update();
        return code;
    }

    /** 코드를 지우면서 꺼낸다. 없거나 만료면 빈 값 (verifier나 용도가 틀려도 코드는 이미 지워졌다) */
    @Transactional
    Optional<Entry> take(Purpose purpose, String code) {
        if (code == null || code.length() > 64) {
            return Optional.empty();
        }
        return jdbc.sql("""
                        DELETE FROM oauth_exchange_codes WHERE code_hash = ?
                        RETURNING purpose, code_challenge, provider, provider_user_id, expires_at
                        """)
                .param(hash(code))
                .query((rs, row) -> new Entry(Purpose.valueOf(rs.getString(1)), rs.getString(2),
                        LoginProvider.valueOf(rs.getString(3)), rs.getString(4), rs.getTimestamp(5).toInstant()))
                .optional()
                .filter(entry -> entry.purpose() == purpose)
                .filter(entry -> clock.instant().isBefore(entry.expiresAt()));
    }

    private static byte[] hash(String code) {
        return Pkce.sha256(code.getBytes(StandardCharsets.US_ASCII));
    }

    /** 로그인 코드로 탈퇴하거나 탈퇴 코드로 로그인하지 못하게 */
    enum Purpose { LOGIN, WITHDRAWAL }

    record Entry(Purpose purpose, String codeChallenge, LoginProvider provider, String providerUserId, Instant expiresAt) {
    }
}
