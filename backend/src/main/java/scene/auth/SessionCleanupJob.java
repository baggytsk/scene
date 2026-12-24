package scene.auth;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import scene.common.batch.BatchRuns;

/** 끊기거나 만료된 지 30일 지난 로그인 기록을 지운다 (처리방침의 보유 기간) */
@Component
public class SessionCleanupJob {

    static final String JOB = "session-cleanup";
    static final Duration KEEP = Duration.ofDays(30);
    static final int CHUNK = 1000;

    private final JdbcClient jdbc;
    private final BatchRuns batchRuns;
    private final TransactionTemplate tx;
    private final Clock clock;

    SessionCleanupJob(JdbcClient jdbc, BatchRuns batchRuns, TransactionTemplate tx, Clock clock) {
        this.jdbc = jdbc;
        this.batchRuns = batchRuns;
        this.tx = tx;
        this.clock = clock;
    }

    /** 매일 05:00 (서울) */
    @Scheduled(cron = "0 0 5 * * *", zone = "Asia/Seoul")
    @SchedulerLock(name = JOB, lockAtLeastFor = "PT1M")
    public void run() {
        batchRuns.run(JOB, this::cleanAll);
    }

    int cleanAll() {
        Timestamp cutoff = Timestamp.from(clock.instant().minus(KEEP));
        int total = 0;
        int done;
        do {
            // LEAST는 빈 값(끊지 않은 세션의 revoked_at)을 빼고 고른다
            done = tx.execute(s -> jdbc.sql("""
                            DELETE FROM login_sessions WHERE id IN (
                                SELECT id FROM login_sessions
                                WHERE LEAST(revoked_at, refresh_expires_at) <= :cutoff LIMIT :limit)
                            """)
                    .param("cutoff", cutoff)
                    .param("limit", CHUNK)
                    .update());
            total += done;
        } while (done == CHUNK);
        return total;
    }
}
