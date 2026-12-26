package scene.admin;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import scene.user.WithdrawalCompleted;

/** 서비스 관리자가 한 일의 기록 (FN-51). 그 일과 같은 트랜잭션에서 쓴다. 보는 화면은 없고 필요할 때 SQL로 본다 */
@Component
public class AdminActions {

    /** 소유자나 동아리 이름을 바꾼 이유의 보관 기간. 개인정보 처리방침에 적은 것과 같다 */
    static final Duration KEEP_REASON = Duration.ofDays(365);

    private final JdbcClient jdbc;

    AdminActions(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void ownerRecovered(long adminId, long clubId, long previousOwnerId, long newOwnerId, String reason, Instant now) {
        jdbc.sql("""
                        INSERT INTO admin_actions (action, admin_user_id, subject_user_id, club_id, previous_user_id, reason, created_at)
                        VALUES ('OWNER_RECOVERED', :admin, :subject, :club, :previous, :reason, :now)
                        """)
                .param("admin", adminId)
                .param("subject", newOwnerId)
                .param("club", clubId)
                .param("previous", previousOwnerId)
                .param("reason", reason)
                .param("now", Timestamp.from(now))
                .update();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void adminChanged(boolean granted, long adminId, long subjectId, Instant now) {
        jdbc.sql("""
                        INSERT INTO admin_actions (action, admin_user_id, subject_user_id, created_at)
                        VALUES (:action, :admin, :subject, :now)
                        """)
                .param("action", granted ? "ADMIN_GRANTED" : "ADMIN_REVOKED")
                .param("admin", adminId)
                .param("subject", subjectId)
                .param("now", Timestamp.from(now))
                .update();
    }

    /** 이유에 그 사람 이야기가 있을 수 있다 */
    @EventListener
    void withdrawn(WithdrawalCompleted event) {
        jdbc.sql("""
                        UPDATE admin_actions SET reason = NULL
                        WHERE reason IS NOT NULL AND (subject_user_id = :user OR previous_user_id = :user)
                        """)
                .param("user", event.userId())
                .update();
    }

    int clearOldReasons(Instant now) {
        Timestamp cutoff = Timestamp.from(now.minus(KEEP_REASON));
        int names = jdbc.sql("UPDATE club_name_history SET reason = NULL WHERE reason IS NOT NULL AND created_at <= :cutoff")
                .param("cutoff", cutoff)
                .update();
        return names + jdbc.sql("UPDATE admin_actions SET reason = NULL WHERE reason IS NOT NULL AND created_at <= :cutoff")
                .param("cutoff", cutoff)
                .update();
    }
}
