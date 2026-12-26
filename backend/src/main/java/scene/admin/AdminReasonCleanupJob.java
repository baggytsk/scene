package scene.admin;

import java.time.Clock;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import scene.common.batch.BatchRuns;

/** 1년이 지난 소유자 변경 · 동아리 이름 변경 이유를 비운다. 누가 무엇을 바꿨는지는 남는다 */
@Component
public class AdminReasonCleanupJob {

    static final String JOB = "admin-reason-cleanup";

    private final AdminActions actions;
    private final BatchRuns batchRuns;
    private final Clock clock;

    AdminReasonCleanupJob(AdminActions actions, BatchRuns batchRuns, Clock clock) {
        this.actions = actions;
        this.batchRuns = batchRuns;
        this.clock = clock;
    }

    /** 매일 04:40 (서울) */
    @Scheduled(cron = "0 40 4 * * *", zone = "Asia/Seoul")
    @SchedulerLock(name = JOB, lockAtLeastFor = "PT1M")
    public void run() {
        batchRuns.run(JOB, () -> actions.clearOldReasons(clock.instant()));
    }
}
