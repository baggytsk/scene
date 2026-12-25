package scene.reservation;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import scene.common.batch.BatchRuns;
import scene.notification.NotificationType;

/**
 * 물품 반납 알림 (FN-4). 반납일 아침에 빌린 사람에게, 다음 날 아침에도 반납하지 않았으면 예약 승인 권한자에게도.
 * 낮에 매시간 돌지만 중복 방지 키(기준 = 반납 기한)로 예약마다 한 번씩만 생긴다. 하루짜리 대여는 당일 안내가 없다.
 */
@Component
class ItemReturnReminderJob {

    static final String JOB = "item-return-reminder";
    private static final Duration DAY = Duration.ofDays(1);

    private final ReservationStore store;
    private final BatchRuns batchRuns;
    private final TransactionTemplate tx;
    private final JdbcClient jdbc;
    private final Clock clock;

    ItemReturnReminderJob(ReservationStore store, BatchRuns batchRuns, TransactionTemplate tx, JdbcClient jdbc,
            Clock clock) {
        this.store = store;
        this.batchRuns = batchRuns;
        this.tx = tx;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** 09시부터 20시까지 매시 정각 (서울). 아침에 서버가 멈췄어도 그날 안에 보낸다 */
    @Scheduled(cron = "0 0 9-20 * * *", zone = "Asia/Seoul")
    @SchedulerLock(name = JOB, lockAtLeastFor = "PT1M")
    public void run() {
        batchRuns.runIfAny(JOB, () -> tx.execute(s -> remind()));
    }

    /** @return 알릴 대여 수 (이미 만든 알림도 센다) */
    int remind() {
        Instant now = clock.instant();
        List<Loan> dueToday = loans(now, now.plus(DAY), true);
        for (Loan loan : dueToday) {
            if (loan.activeOwnerId() != null) {
                store.notify(List.of(loan.activeOwnerId()), NotificationType.RESERVATION_ENDING, loan.id(),
                        loan.ownerId(), null, loan.endsAt());
            }
        }
        List<Loan> overdue = loans(now.minus(DAY), now, false);
        for (Loan loan : overdue) {
            List<Long> to = new ArrayList<>(store.approvers(loan.club()));
            if (loan.activeOwnerId() != null) {
                to.add(loan.activeOwnerId());
            }
            store.notify(to, NotificationType.ITEM_OVERDUE, loan.id(), loan.ownerId(), null, loan.endsAt());
        }
        return dueToday.size() + overdue.size();
    }

    /** 기한이 (after, until]인, 빌려 가서 반납하지 않은 물품 */
    private List<Loan> loans(Instant after, Instant until, boolean skipOneDay) {
        return jdbc.sql("""
                        SELECT r.id, r.ends_at, r.owner_user_id, c.id AS club_id, c.owner_user_id AS club_owner_id,
                               m.user_id IS NOT NULL AND u.status = 'ACTIVE' AS active
                        FROM reservations r
                        JOIN resources s ON s.id = r.resource_id AND s.kind = 'ITEM'
                        JOIN clubs c ON c.id = r.club_id AND c.deleted_at IS NULL
                        JOIN users u ON u.id = r.owner_user_id
                        LEFT JOIN club_memberships m ON m.club_id = r.club_id AND m.user_id = r.owner_user_id
                                                    AND m.status = 'ACTIVE'
                        WHERE r.status = 'CONFIRMED' AND r.ends_at > :after AND r.ends_at <= :until
                          AND (NOT :skipOneDay OR r.starts_at < r.ends_at - interval '1 day')
                        ORDER BY r.id
                        """)
                .param("after", Timestamp.from(after))
                .param("until", Timestamp.from(until))
                .param("skipOneDay", skipOneDay)
                .query((rs, n) -> new Loan(rs.getLong("id"), rs.getTimestamp("ends_at").toInstant(),
                        rs.getLong("owner_user_id"), rs.getBoolean("active") ? rs.getLong("owner_user_id") : null,
                        new ReservationStore.ClubRow(rs.getLong("club_id"), rs.getLong("club_owner_id"))))
                .list();
    }

    private record Loan(long id, Instant endsAt, long ownerId, @Nullable Long activeOwnerId,
            ReservationStore.ClubRow club) {
    }
}
