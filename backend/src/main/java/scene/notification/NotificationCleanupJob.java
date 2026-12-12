package scene.notification;

import java.sql.Timestamp;
import java.time.Clock;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import scene.common.batch.BatchRuns;

/**
 * 90일 지난 알림을 지운다 (FN-6 보관 기간). 알림함은 읽을 때도 같은 기준으로 거른다.
 * 끊기거나 만료된 로그인 세션의 푸시 기기 행도 지운다 (보낼 때는 이미 거르고 있다).
 */
@Component
public class NotificationCleanupJob {

    static final String JOB = "notification-cleanup";
    static final int CHUNK = 1000;

    private final JdbcClient jdbc;
    private final BatchRuns batchRuns;
    private final TransactionTemplate tx;
    private final Clock clock;

    NotificationCleanupJob(JdbcClient jdbc, BatchRuns batchRuns, TransactionTemplate tx, Clock clock) {
        this.jdbc = jdbc;
        this.batchRuns = batchRuns;
        this.tx = tx;
        this.clock = clock;
    }

    /** 매일 04:30 (서울) */
    @Scheduled(cron = "0 30 4 * * *", zone = "Asia/Seoul")
    @SchedulerLock(name = JOB, lockAtLeastFor = "PT1M")
    public void run() {
        batchRuns.run(JOB, this::cleanAll);
    }

    int cleanAll() {
        Timestamp cutoff = Timestamp.from(clock.instant().minus(NotificationQueryService.KEEP));
        int total = 0;
        int done;
        do {
            done = tx.execute(s -> jdbc.sql("""
                            DELETE FROM notifications WHERE id IN (
                                SELECT id FROM notifications WHERE created_at <= :cutoff LIMIT :limit)
                            """)
                    .param("cutoff", cutoff)
                    .param("limit", CHUNK)
                    .update());
            total += done;
        } while (done == CHUNK);
        total += tx.execute(s -> jdbc.sql("""
                        DELETE FROM push_devices d USING login_sessions s
                        WHERE s.id = d.session_id AND (s.revoked_at IS NOT NULL OR s.expires_at <= :now)
                        """)
                .param("now", Timestamp.from(clock.instant()))
                .update());
        return total;
    }
}
