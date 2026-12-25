package scene.reservation;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * 확정 예약 시작 · 종료 10분 전 알림 (FN-6). 받는 사람은 담당자 · 함께하는 사람 중 지금 활동 부원인 회원.
 * 구간이 '지금 이후 10분'이라 서버가 멈췄던 사이의 알림은 나중에 보내지 않고, 중복 방지 키(기준 = 시작 · 종료 시각)로
 * 1분마다 돌아도 한 번만 생긴다. 물품은 {@link ItemReturnReminderJob}. 시작 10분 안쪽에 만든 예약은 시작 알림이 없다.
 */
@Component
class ReservationReminderJob {

    static final String JOB = "reservation-reminder";
    static final Duration BEFORE = Duration.ofMinutes(10);

    private final NotificationWriter notifications;
    private final BatchRuns batchRuns;
    private final TransactionTemplate tx;
    private final JdbcClient jdbc;
    private final Clock clock;

    ReservationReminderJob(NotificationWriter notifications, BatchRuns batchRuns, TransactionTemplate tx,
            JdbcClient jdbc, Clock clock) {
        this.notifications = notifications;
        this.batchRuns = batchRuns;
        this.tx = tx;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** 1분마다 */
    @Scheduled(cron = "0 * * * * *", zone = "Asia/Seoul")
    @SchedulerLock(name = JOB, lockAtMostFor = "PT2M")
    public void run() {
        batchRuns.runIfAny(JOB, () -> tx.execute(s -> remind()));
    }

    /** @return 알림을 받을 예약 · 시점 수 (이미 만든 알림도 센다) */
    int remind() {
        Instant now = clock.instant();
        int count = 0;
        for (Due due : due(now, "starts_at", true)) {
            notifications.writeAsRead(due.recipients(), NotificationType.RESERVATION_STARTING,
                    NotificationTarget.reservation(due.reservationId()), due.at());
            count++;
        }
        for (Due due : due(now, "ends_at", false)) {
            notifications.writeAsRead(due.recipients(), NotificationType.RESERVATION_ENDING,
                    NotificationTarget.reservation(due.reservationId()), due.at());
            count++;
        }
        return count;
    }

    /** 그 시각 열이 (지금, 지금 + 10분]인 확정 예약과 받는 사람 */
    private List<Due> due(Instant now, String column, boolean skipLateCreated) {
        Map<Long, Due> result = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT r.id, r.%1$s AS at, p.user_id
                        FROM reservations r
                        JOIN clubs c ON c.id = r.club_id AND c.deleted_at IS NULL
                        JOIN resources s ON s.id = r.resource_id AND s.kind = 'SPACE'
                        JOIN LATERAL (
                            SELECT r.owner_user_id AS user_id
                            UNION
                            SELECT rp.user_id FROM reservation_participants rp WHERE rp.reservation_id = r.id
                        ) p ON true
                        JOIN club_memberships m ON m.club_id = r.club_id AND m.user_id = p.user_id AND m.status = 'ACTIVE'
                        JOIN users u ON u.id = p.user_id AND u.status = 'ACTIVE'
                        WHERE r.status = 'CONFIRMED' AND r.kind = 'RESERVATION'
                          AND r.%1$s > :now AND r.%1$s <= :until
                          AND (NOT :skipLate OR r.created_at <= r.starts_at - interval '10 minutes')
                        ORDER BY r.id
                        """.formatted(column))
                .param("now", Timestamp.from(now))
                .param("until", Timestamp.from(now.plus(BEFORE)))
                .param("skipLate", skipLateCreated)
                .query((rs, n) -> {
                    Instant at = rs.getTimestamp("at").toInstant();
                    result.computeIfAbsent(rs.getLong("id"), id -> new Due(id, at, new ArrayList<>()))
                            .recipients().add(rs.getLong("user_id"));
                    return null;
                })
                .list();
        return List.copyOf(result.values());
    }

    private record Due(long reservationId, Instant at, List<Long> recipients) {
    }
}
