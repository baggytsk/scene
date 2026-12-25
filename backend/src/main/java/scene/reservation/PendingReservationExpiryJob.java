package scene.reservation;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import scene.common.batch.BatchRuns;
import scene.notification.NotificationType;

/**
 * 시작이 지난 승인 대기를 거절(시작 지남)한다. 물품은 시작일이 끝난 뒤에. 화면 · 처리 API는 읽을 때 이미 시작 지난 대기를 끝난 것으로 보고,
 * 이 작업은 상태를 맞추고 담당자 · 함께하는 사람에게 알린다. 다시 돌려도 결과가 같다.
 */
@Component
class PendingReservationExpiryJob {

    static final String JOB = "reservation-pending-expiry";
    static final int CHUNK = 100;
    /** 시작이 이보다 오래 지난 대기는 알림 없이 상태만 (첫 실행 · 오래 멈췄던 뒤 옛 알림이 쏟아지지 않게) */
    static final Duration NOTIFY_WITHIN = Duration.ofDays(7);

    private final ReservationStore store;
    private final BatchRuns batchRuns;
    private final TransactionTemplate tx;
    private final JdbcClient jdbc;
    private final Clock clock;

    PendingReservationExpiryJob(ReservationStore store, BatchRuns batchRuns, TransactionTemplate tx, JdbcClient jdbc,
            Clock clock) {
        this.store = store;
        this.batchRuns = batchRuns;
        this.tx = tx;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** 10분마다 */
    @Scheduled(cron = "0 */10 * * * *", zone = "Asia/Seoul")
    @SchedulerLock(name = JOB, lockAtLeastFor = "PT1M")
    public void run() {
        batchRuns.run(JOB, this::expireAll);
    }

    /** 묶음마다 한 트랜잭션. 묶음이 다 차지 않으면 끝 */
    int expireAll() {
        int total = 0;
        int done;
        do {
            done = tx.execute(s -> expireChunk());
            total += done;
        } while (done == CHUNK);
        return total;
    }

    private int expireChunk() {
        Instant now = clock.instant();
        List<Row> rows = jdbc.sql("""
                        SELECT r.id, r.owner_user_id, r.starts_at, c.deleted_at IS NULL AS alive
                        FROM reservations r JOIN clubs c ON c.id = r.club_id JOIN resources s ON s.id = r.resource_id
                        WHERE r.status = 'PENDING'
                          AND r.starts_at <= CASE s.kind WHEN 'ITEM' THEN CAST(:itemOpenAfter AS timestamptz)
                                                         ELSE CAST(:now AS timestamptz) END
                        ORDER BY r.id
                        LIMIT :limit
                        FOR UPDATE OF r SKIP LOCKED
                        """)
                .param("now", Timestamp.from(now))
                .param("itemOpenAfter", Timestamp.from(ResourceKind.ITEM.openAfter(now)))
                .param("limit", CHUNK)
                .query((rs, n) -> new Row(rs.getLong("id"), rs.getLong("owner_user_id"),
                        rs.getTimestamp("starts_at").toInstant(), rs.getBoolean("alive")))
                .list();
        for (Row row : rows) {
            jdbc.sql("""
                            UPDATE reservations
                            SET status = 'REJECTED', end_reason = 'EXPIRED', decided_at = :now, updated_at = :now
                            WHERE id = :id
                            """)
                    .param("now", Timestamp.from(now))
                    .param("id", row.id())
                    .update();
            if (row.alive() && row.startsAt().isAfter(now.minus(NOTIFY_WITHIN))) {
                store.notifyPeople(row.id(), NotificationType.RESERVATION_REJECTED, row.ownerUserId(), null, now);
            }
        }
        return rows.size();
    }

    private record Row(long id, long ownerUserId, Instant startsAt, boolean alive) {
    }
}
