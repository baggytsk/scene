package scene.auth;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** 한 번 쓴 로그인 nonce (V23 {@code used_login_nonces}). 원문은 저장하지 않고 SHA-256만 */
@Repository
class UsedNonces {

    private final JdbcClient jdbc;
    private final Clock clock;

    UsedNonces(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * 처음 쓰는 값이면 true. 동시에 와도 기본 키가 한쪽만 통과시킨다.
     *
     * @param keepFor 토큰을 받아 주는 시간보다 길어야 한다 (먼저 지우면 다시 쓸 수 있다)
     */
    @Transactional
    boolean use(String nonce, Duration keepFor) {
        Instant now = clock.instant();
        jdbc.sql("DELETE FROM used_login_nonces WHERE expires_at <= ?").param(Timestamp.from(now)).update();
        return jdbc.sql("INSERT INTO used_login_nonces (nonce_hash, expires_at) VALUES (?, ?) ON CONFLICT DO NOTHING")
                .params(Pkce.sha256(nonce.getBytes(StandardCharsets.US_ASCII)), Timestamp.from(now.plus(keepFor)))
                .update() == 1;
    }
}
