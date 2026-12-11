package scene.club;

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
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;

/**
 * 30일 동안 처리되지 않은 가입 신청을 만료로 (FN-68). 화면은 읽을 때 이미 같은 기준으로 판정하고,
 * 이 작업은 상태 · 이력을 맞추고 신청자에게 알린다. 다시 돌려도 결과가 같다.
 */
@Component
public class ApplicationExpiryJob {

    static final String JOB = "club-application-expiry";
    static final int CHUNK = 100;
    /** 만료된 지 이보다 오래된 신청은 알림 없이 상태만 (첫 실행 · 오래 멈췄던 뒤 옛 알림이 쏟아지지 않게) */
    static final Duration NOTIFY_WITHIN = Duration.ofDays(7);

    private final MembershipService memberships;
    private final ClubMembershipRepository repository;
    private final NotificationWriter notifications;
    private final BatchRuns batchRuns;
    private final TransactionTemplate tx;
    private final JdbcClient jdbc;
    private final Clock clock;

    ApplicationExpiryJob(MembershipService memberships, ClubMembershipRepository repository,
            NotificationWriter notifications, BatchRuns batchRuns, TransactionTemplate tx, JdbcClient jdbc,
            Clock clock) {
        this.memberships = memberships;
        this.repository = repository;
        this.notifications = notifications;
        this.batchRuns = batchRuns;
        this.tx = tx;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** 매일 04:10 (서울) */
    @Scheduled(cron = "0 10 4 * * *", zone = "Asia/Seoul")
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
        Instant notifyAfter = now.minus(ClubQueryService.APPLICATION_TTL).minus(NOTIFY_WITHIN);
        List<Row> rows = jdbc.sql("""
                        SELECT m.club_id, m.user_id, m.applied_at,
                               c.deleted_at IS NULL AND u.status <> 'WITHDRAWN' AS reachable
                        FROM club_memberships m
                        JOIN clubs c ON c.id = m.club_id
                        JOIN users u ON u.id = m.user_id
                        WHERE m.status = 'PENDING' AND m.applied_at <= :cutoff
                        ORDER BY m.id
                        LIMIT :limit
                        FOR UPDATE OF m SKIP LOCKED
                        """)
                .param("cutoff", Timestamp.from(now.minus(ClubQueryService.APPLICATION_TTL)))
                .param("limit", CHUNK)
                .query((rs, n) -> new Row(rs.getLong("club_id"), rs.getLong("user_id"),
                        rs.getTimestamp("applied_at").toInstant(), rs.getBoolean("reachable")))
                .list();
        for (Row row : rows) {
            memberships.expire(repository.findByClubIdAndUserId(row.clubId(), row.userId()).orElseThrow(), now);
            if (row.reachable() && row.appliedAt().isAfter(notifyAfter)) {
                notifications.write(List.of(row.userId()), NotificationType.CLUB_EXPIRED,
                        NotificationTarget.club(row.clubId()), row.userId(), null, row.appliedAt());
            }
        }
        return rows.size();
    }

    private record Row(long clubId, long userId, Instant appliedAt, boolean reachable) {
    }
}
