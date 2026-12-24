package scene.report;

import java.time.Clock;
import java.time.Instant;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import scene.common.batch.BatchRuns;

/** 기간이 끝난 정지를 풀고 활동으로 되돌린다. 취소된 행사 신청은 돌아오지 않는다 */
@Component
public class SuspensionReleaseJob {

    static final String JOB = "suspension-release";

    private final Suspensions suspensions;
    private final BatchRuns batchRuns;
    private final Clock clock;

    SuspensionReleaseJob(Suspensions suspensions, BatchRuns batchRuns, Clock clock) {
        this.suspensions = suspensions;
        this.batchRuns = batchRuns;
        this.clock = clock;
    }

    /** 5분마다 */
    @Scheduled(cron = "0 */5 * * * *", zone = "Asia/Seoul")
    @SchedulerLock(name = JOB, lockAtMostFor = "PT4M")
    public void run() {
        batchRuns.runIfAny(JOB, this::releaseAll);
    }

    int releaseAll() {
        Instant now = clock.instant();
        int released = 0;
        for (long userId : suspensions.due(now)) {
            if (suspensions.release(userId, now)) {
                released++;
            }
        }
        return released;
    }
}
