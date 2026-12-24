package scene.auth;

import java.sql.Timestamp;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import scene.user.WithdrawalCompleted;
import scene.user.WithdrawalRequested;

/** 탈퇴: 신청하면 모든 기기에서 로그아웃(푸시도 멈춤), 완료하면 세션 · 푸시 기기 행을 지운다 */
@Component
class SessionWithdrawal {

    private final JdbcClient jdbc;

    SessionWithdrawal(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @EventListener
    void requested(WithdrawalRequested event) {
        jdbc.sql("""
                        UPDATE login_sessions SET revoked_at = :now, revoke_reason = 'WITHDRAWAL'
                        WHERE user_id = :user AND revoked_at IS NULL
                        """)
                .param("now", Timestamp.from(event.at()))
                .param("user", event.userId())
                .update();
    }

    /** 푸시 기기 행은 세션 행과 함께 지워진다 (ON DELETE CASCADE) */
    @EventListener
    void completed(WithdrawalCompleted event) {
        jdbc.sql("DELETE FROM login_sessions WHERE user_id = :user").param("user", event.userId()).update();
    }
}
