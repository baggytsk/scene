package scene.notification;

import java.sql.Timestamp;
import java.time.Clock;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 푸시 받을 기기 (FN-34). 로그인 세션 하나 = 기기 하나. 같은 폰에서 다른 계정으로 로그인하면 같은 토큰이
 * 다른 세션으로 오므로 옛 세션의 행을 지우고 옮긴다. 끊긴 세션의 기기로는 보내지 않는다 (발송 작업이 거른다).
 */
@Service
public class PushDeviceService {

    public enum Platform {
        IOS,
        ANDROID
    }

    private final JdbcClient jdbc;
    private final Clock clock;

    PushDeviceService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional
    public void register(long sessionId, String token, Platform platform) {
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.sql("DELETE FROM push_devices WHERE token = :token AND session_id <> :session")
                .param("token", token)
                .param("session", sessionId)
                .update();
        jdbc.sql("""
                        INSERT INTO push_devices (session_id, token, platform, created_at, updated_at)
                        VALUES (:session, :token, :platform, :now, :now)
                        ON CONFLICT (session_id) DO UPDATE
                        SET token = EXCLUDED.token, platform = EXCLUDED.platform, updated_at = EXCLUDED.updated_at
                        """)
                .param("session", sessionId)
                .param("token", token)
                .param("platform", platform.name())
                .param("now", now)
                .update();
    }

    @Transactional
    public void unregister(long sessionId) {
        jdbc.sql("DELETE FROM push_devices WHERE session_id = :session").param("session", sessionId).update();
    }
}
