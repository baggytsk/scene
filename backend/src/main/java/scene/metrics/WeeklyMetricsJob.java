package scene.metrics;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import scene.common.batch.BatchRuns;

/**
 * 지난주 활동 회원을 저장한다. 월요일 새벽에 못 돌면 채우지 않는다: 그 뒤에는 다시 온 회원이 빠져 너무 적게 나오므로
 * 틀린 숫자 대신 '기록 없음'으로 둔다.
 */
@Component
public class WeeklyMetricsJob {

    static final String JOB = "weekly-metrics";

    private final WeeklyMetrics metrics;
    private final BatchRuns batchRuns;

    WeeklyMetricsJob(WeeklyMetrics metrics, BatchRuns batchRuns) {
        this.metrics = metrics;
        this.batchRuns = batchRuns;
    }

    /** 월요일 00:05부터 05:05까지 매시 (서울). 처음 한 번만 저장한다 */
    @Scheduled(cron = "0 5 0-5 * * MON", zone = "Asia/Seoul")
    @SchedulerLock(name = JOB, lockAtLeastFor = "PT1M")
    public void run() {
        batchRuns.runIfAny(JOB, metrics::saveLastWeek);
    }
}
