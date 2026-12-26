package scene.reservation;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import scene.common.batch.BatchRuns;

/**
 * 예약이 끝나고 90일 지난 사용 후 기록(메시지 · 사진)을 지운다. 처리방침 2절의 보유 기간.
 * 사진은 {@code DELETED} 표시까지 (파일 정리는 아직 없다)
 * 거절하고 90일 지난 예약 거절 사유와 끝난 정기 예약의 부원도 함께 비운다
 */
@Component
class ReturnCleanupJob {

    static final String JOB = "reservation-return-cleanup";
    static final int CHUNK = 200;

    private final ReservationReturnService returns;
    private final ReservationService reservations;
    private final RecurringReservationService recurring;
    private final BatchRuns batchRuns;

    ReturnCleanupJob(ReservationReturnService returns, ReservationService reservations,
            RecurringReservationService recurring, BatchRuns batchRuns) {
        this.reservations = reservations;
        this.returns = returns;
        this.recurring = recurring;
        this.batchRuns = batchRuns;
    }

    /** 매일 04:40 (서울) */
    @Scheduled(cron = "0 40 4 * * *", zone = "Asia/Seoul")
    @SchedulerLock(name = JOB, lockAtLeastFor = "PT1M")
    public void run() {
        batchRuns.run(JOB, this::cleanAll);
    }

    int cleanAll() {
        int total = reservations.clearExpiredRejectReasons() + recurring.clearEndedMembers();
        int done;
        do {
            done = returns.deleteExpired(CHUNK);
            total += done;
        } while (done == CHUNK);
        return total;
    }
}
