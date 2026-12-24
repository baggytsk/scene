package scene.report;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import scene.common.batch.BatchRuns;

/**
 * 보관 기간이 지난 신고를 지운다. <b>되돌릴 수 없다.</b> 기간은 개인정보 처리방침에 적은 것과 같다.
 * 처리를 놓친 신고도 끝없이 남지 않게 접수한 때부터의 상한을 함께 둔다.
 */
@Component
public class ReportCleanupJob {

    static final String JOB = "report-cleanup";
    static final Duration KEEP_HANDLED = Duration.ofDays(90);
    static final Duration KEEP_AT_MOST = Duration.ofDays(180);

    private final JdbcClient jdbc;
    private final BatchRuns batchRuns;
    private final Clock clock;

    ReportCleanupJob(JdbcClient jdbc, BatchRuns batchRuns, Clock clock) {
        this.jdbc = jdbc;
        this.batchRuns = batchRuns;
        this.clock = clock;
    }

    /** 매일 04:45 (서울): 사진 파일 정리(05:10) 전에 */
    @Scheduled(cron = "0 45 4 * * *", zone = "Asia/Seoul")
    @SchedulerLock(name = JOB, lockAtLeastFor = "PT1M")
    public void run() {
        batchRuns.run(JOB, this::cleanAll);
    }

    int cleanAll() {
        Instant now = clock.instant();
        return jdbc.sql("DELETE FROM reports WHERE handled_at <= :handled OR created_at <= :created")
                .param("handled", Timestamp.from(now.minus(KEEP_HANDLED)))
                .param("created", Timestamp.from(now.minus(KEEP_AT_MOST)))
                .update();
    }
}
