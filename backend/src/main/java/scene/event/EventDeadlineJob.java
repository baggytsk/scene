package scene.event;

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
import scene.notification.NotificationCategory;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;

/**
 * 스크랩한 행사의 신청 마감이 24시간 안으로 다가오면 알림을 켠 사람에게 한 번 알린다. 낮(서울 9시 ~ 21시)에만 매시간.
 *
 * <p>적힌 신청 마감만 본다: 적히지 않았거나 시작이 더 이른 행사도 시작을 마감으로 치지 않는다.
 * 끝난 행사와 마지막 수업이 끝난 매주 수업은 빼고, 앱 신청은 지금 신청할 수 있을 때만 알린다 (시작 전이고 자리가 남은 종류가 있음).
 * 한 번만 가는 것은 알림의 중복 방지 키(행사 + 받는 사람 + 마감 시각)가 지킨다. 마감이 바뀌면 새 시각으로 한 번 더 간다.
 * 서버가 몇 시간 멈췄어도 마감 전이면 다음 실행이 보낸다.
 */
@Component
class EventDeadlineJob {

    static final String JOB = "event-deadline";
    static final Duration BEFORE = Duration.ofHours(24);

    /** 적힌 신청 마감 */
    private static final String CLOSES_AT = """
            (CASE e.apply_method
                WHEN 'EXTERNAL' THEN e.external_closes_at
                WHEN 'IN_APP' THEN (SELECT f.closes_at FROM event_application_forms f WHERE f.event_id = e.id)
            END)""";

    /** 신청을 받고 있는 공개 행사 */
    private static final String CLOSING = """
             e.deleted_at IS NULL AND e.status = 'PUBLISHED' AND e.last_ends_at > :now
             AND NOT COALESCE((e.source_details ->> 'closed')::boolean, false)
             AND (e.apply_method <> 'IN_APP' OR (
                 (e.weekly_days IS NOT NULL OR e.starts_at > :now)
                 AND EXISTS (SELECT 1 FROM event_ticket_types t WHERE t.event_id = e.id AND t.deleted_at IS NULL
                             AND (t.capacity IS NULL OR t.applied_count < t.capacity))))
             AND """ + " " + CLOSES_AT + " > :now AND " + CLOSES_AT + " <= :until";

    private final JdbcClient jdbc;
    private final NotificationWriter notifications;
    private final TransactionTemplate tx;
    private final BatchRuns batchRuns;
    private final Clock clock;

    EventDeadlineJob(JdbcClient jdbc, NotificationWriter notifications, TransactionTemplate tx, BatchRuns batchRuns,
            Clock clock) {
        this.jdbc = jdbc;
        this.notifications = notifications;
        this.tx = tx;
        this.batchRuns = batchRuns;
        this.clock = clock;
    }

    @Scheduled(cron = "0 0 9-21 * * *", zone = "Asia/Seoul")
    @SchedulerLock(name = JOB, lockAtLeastFor = "PT1M")
    public void run() {
        batchRuns.runIfAny(JOB, this::notifyClosing);
    }

    /** @return 알림을 받을 사람 수 (이미 알린 사람도 센다) */
    int notifyClosing() {
        Instant now = clock.instant();
        List<Long> events = jdbc.sql("SELECT e.id FROM events e WHERE " + CLOSING
                        + " AND EXISTS (SELECT 1 FROM event_scraps s WHERE s.event_id = e.id) ORDER BY e.id")
                .param("now", Timestamp.from(now))
                .param("until", Timestamp.from(now.plus(BEFORE)))
                .query(Long.class)
                .list();
        int total = 0;
        for (long event : events) {
            total += tx.execute(s -> notifyOne(event, now));
        }
        return total;
    }

    /** 행사 행을 잡고 다시 본다: 그 사이 취소되거나 마감이 바뀐 행사를 옛 시각으로 알리지 않는다 */
    private int notifyOne(long event, Instant now) {
        jdbc.sql("SELECT id FROM events WHERE id = :event FOR SHARE").param("event", event).query(Long.class).single();
        Instant closesAt = jdbc.sql("SELECT " + CLOSES_AT + " AS closes_at FROM events e WHERE e.id = :event AND " + CLOSING)
                .param("event", event)
                .param("now", Timestamp.from(now))
                .param("until", Timestamp.from(now.plus(BEFORE)))
                .query((rs, n) -> EventStore.instant(rs, "closes_at"))
                .optional()
                .orElse(null);
        if (closesAt == null) {
            return 0;
        }
        // 마감이 하루도 남지 않았을 때 스크랩한 사람은 이미 마감을 보고 있다
        List<Long> recipients = jdbc.sql("""
                        SELECT s.user_id
                        FROM event_scraps s
                        JOIN users u ON u.id = s.user_id AND u.status = 'ACTIVE'
                        JOIN notification_choices c ON c.user_id = s.user_id AND c.category = :category AND c.enabled
                        WHERE s.event_id = :event AND s.created_at < :windowStart
                          AND NOT EXISTS (SELECT 1 FROM event_applied_marks m WHERE m.event_id = s.event_id AND m.user_id = s.user_id)
                          AND NOT EXISTS (SELECT 1 FROM event_applications a
                                          WHERE a.event_id = s.event_id AND a.user_id = s.user_id AND a.status = 'APPLIED')
                        ORDER BY s.user_id
                        """)
                .param("category", NotificationCategory.SCRAP_DEADLINE.name())
                .param("event", event)
                .param("windowStart", Timestamp.from(closesAt.minus(BEFORE)))
                .query(Long.class)
                .list();
        notifications.write(recipients, NotificationType.EVENT_DEADLINE, NotificationTarget.event(event), null, null, closesAt);
        return recipients.size();
    }
}
