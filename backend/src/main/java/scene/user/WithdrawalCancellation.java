package scene.user;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 탈퇴 신청 취소. 회원 행만 잠근다: 완료 작업(동아리 → 회원)과 서로 물리지 않는다.
 * 이미 취소된 예약 · 행사 신청은 돌아오지 않는다.
 */
@Component
public class WithdrawalCancellation {

    private static final Logger log = LoggerFactory.getLogger(WithdrawalCancellation.class);

    private final JdbcClient jdbc;
    private final Clock clock;

    WithdrawalCancellation(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** 완료 작업이 이 회원을 지우는 중이면 끝날 때까지 기다린 뒤의 상태 */
    @Transactional(propagation = Propagation.MANDATORY)
    public UserStatus lock(long userId) {
        jdbc.sql("SELECT id FROM users WHERE id = :user FOR NO KEY UPDATE").param("user", userId).query(Long.class).single();
        return UserStatus.valueOf(jdbc.sql("SELECT status FROM users WHERE id = :user")
                .param("user", userId).query(String.class).single());
    }

    /**
     * 대기 중이면 취소한다. 정지 중에 탈퇴한 회원은 정지로 돌아온다.
     * 잠근 뒤 새 질의로 정지를 읽는다: 그 사이 정지가 풀렸으면 풀린 것으로.
     *
     * @return 바꾸기 전 상태 (대기가 아니었으면 아무것도 바꾸지 않았다)
     */
    @Transactional
    public UserStatus cancel(long userId) {
        UserStatus before = lock(userId);
        if (before == UserStatus.WITHDRAWAL_PENDING) {
            jdbc.sql("""
                            UPDATE users SET status = CASE WHEN EXISTS (SELECT 1 FROM user_suspensions s
                                                                        WHERE s.user_id = users.id AND s.lifted_at IS NULL)
                                                           THEN 'SUSPENDED' ELSE 'ACTIVE' END,
                                             withdrawal_requested_at = NULL,
                                             delete_posts_on_withdrawal = false, updated_at = :now
                            WHERE id = :user
                            """)
                    .param("now", Timestamp.from(clock.instant()))
                    .param("user", userId)
                    .update();
            // 백업에서 되살린 뒤 신청을 다시 넣을 때 취소한 사람을 뺀다 (deploy/README.md 복원)
            log.info("탈퇴 취소: 회원 {}", jdbc.sql("SELECT public_id FROM users WHERE id = :user")
                    .param("user", userId).query(UUID.class).single());
        }
        return before;
    }
}
