package scene.notification;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import scene.common.batch.BatchRuns;
import scene.notification.push.PushMessage;
import scene.notification.push.PushResult;
import scene.notification.push.PushSender;

/**
 * 알림함에 쌓인 알림을 푸시로 보낸다 (FN-6 · 34). 알림을 쓴 트랜잭션과는 따로, 5초마다.
 *
 * <p>한 번 실행 = 기다리는 알림 100개 묶음 하나. 전원에게 가는 서비스 공지는 맨 뒤로 미뤄 다른 알림이 기다리지 않게 한다. 행을 잠그지 않고 읽고(ShedLock이 한 서버만 돌게 한다),
 * 보내기는 트랜잭션 밖에서, 결과는 보낸 묶음마다 짧은 트랜잭션으로 {@code push_status = 'WAITING'}인 행에만 쓴다.
 * Expo가 받지 않은 게 확실할 때만 다음 실행이 다시 보낸다. 받았을 수도 있으면 FAILED로 끝내 두 번 가지 않게 한다.
 */
@Component
public class PushSendJob {

    static final String JOB = "push-send";
    static final int CHUNK = 100;
    /** 이보다 오래 기다린 알림은 보내지 않는다 (서버가 멈췄다 켜져도 옛 푸시가 쏟아지지 않게) */
    static final Duration STALE = Duration.ofHours(1);
    /** 한 회원의 기기 수 상한 (최근 등록 순). 메시지 묶음이 Expo 한도를 넘지 않게 */
    static final int MAX_DEVICES_PER_USER = 10;

    private static final Logger log = LoggerFactory.getLogger(PushSendJob.class);

    private final JdbcClient jdbc;
    private final NotificationContents contents;
    private final PushSender sender;
    private final NotificationChoices choices;
    private final BatchRuns batchRuns;
    private final TransactionTemplate tx;
    private final Clock clock;

    PushSendJob(JdbcClient jdbc, NotificationContents contents, PushSender sender,
            NotificationChoices choices, BatchRuns batchRuns, TransactionTemplate tx, Clock clock) {
        this.jdbc = jdbc;
        this.contents = contents;
        this.sender = sender;
        this.choices = choices;
        this.batchRuns = batchRuns;
        this.tx = tx;
        this.clock = clock;
    }

    /** 5초마다. 배포 중 죽어도 잠금은 1분 뒤 풀린다 (lockAtLeastFor를 두면 그 간격으로만 돈다) */
    @Scheduled(fixedDelay = 5_000)
    @SchedulerLock(name = JOB, lockAtMostFor = "PT1M")
    public void run() {
        batchRuns.runIfAny(JOB, this::sendOnce);
    }

    /** @return 상태를 정한 알림 수 (다음에 다시 보낼 것은 세지 않는다) */
    int sendOnce() {
        Instant now = clock.instant();
        List<Long> skipped = new ArrayList<>();
        List<Waiting> waiting = new ArrayList<>();
        jdbc.sql("""
                        SELECT n.id, n.public_id, n.user_id, n.type, n.target_type, n.target_id, n.actor_user_id,
                               n.created_at, u.push_enabled, u.status, {known} AS known
                        FROM notifications n JOIN users u ON u.id = n.user_id
                        WHERE n.push_status = 'WAITING'
                        ORDER BY n.type = 'SERVICE_NOTICE', n.id
                        LIMIT :limit
                        """.replace("{known}", NotificationContents.KNOWN))
                .param("limit", CHUNK)
                .query(rs -> {
                    if (!rs.getBoolean("known")) {
                        skipped.add(rs.getLong("id"));
                        return;
                    }
                    waiting.add(new Waiting(new NotificationContents.Source(rs.getLong("id"),
                            NotificationType.valueOf(rs.getString("type")),
                            NotificationTarget.Kind.valueOf(rs.getString("target_type")), rs.getLong("target_id"),
                            rs.getObject("actor_user_id", Long.class)),
                            rs.getObject("public_id", UUID.class), rs.getLong("user_id"),
                            rs.getTimestamp("created_at").toInstant(),
                            rs.getBoolean("push_enabled") && "ACTIVE".equals(rs.getString("status"))));
                });
        if (!skipped.isEmpty()) {
            log.warn("모르는 종류라 보내지 않은 알림 {}건", skipped.size());
        }
        if (waiting.isEmpty() && skipped.isEmpty()) {
            return 0;
        }

        // 보내기 직전에 본다: 알림이 만들어진 뒤에 껐어도 가지 않는다. 알림함에는 그대로 남는다
        Map<Long, Map<NotificationCategory, Boolean>> chosen = choices.of(waiting.stream().map(Waiting::userId).toList());
        List<Waiting> sendable = new ArrayList<>();
        for (Waiting w : waiting) {
            if (!w.wantsPush() || turnedOff(w, chosen) || !w.createdAt().isAfter(now.minus(STALE))) {
                skipped.add(w.source().id());
            } else {
                sendable.add(w);
            }
        }
        Map<Long, List<Device>> devices = devices(sendable.stream().map(Waiting::userId).toList(), now);
        Map<Long, NotificationContents.Content> texts = contents.of(sendable.stream().map(Waiting::source).toList());

        List<Outgoing> outgoing = new ArrayList<>();
        for (Waiting w : sendable) {
            List<Device> mine = devices.getOrDefault(w.userId(), List.of());
            NotificationContents.Content content = texts.get(w.source().id());
            if (mine.isEmpty() || content.target() == null) {
                skipped.add(w.source().id());
            } else {
                outgoing.add(new Outgoing(w, content, mine));
            }
        }
        if (!skipped.isEmpty()) {
            tx.executeWithoutResult(s -> setStatus(skipped, "SKIPPED"));
        }

        int decided = skipped.size();
        for (List<Outgoing> chunk : chunks(outgoing)) {
            decided += send(chunk);
        }
        return decided;
    }

    private static boolean turnedOff(Waiting w, Map<Long, Map<NotificationCategory, Boolean>> chosen) {
        NotificationCategory category = w.source().type().category();
        return category != null
                && !chosen.getOrDefault(w.userId(), Map.of()).getOrDefault(category, category.defaultEnabled());
    }

    /** 묶음 하나를 보내고 결과를 쓴다. @return 상태를 정한 알림 수 */
    private int send(List<Outgoing> chunk) {
        List<PushMessage> messages = new ArrayList<>();
        List<Outgoing> owners = new ArrayList<>();
        List<Device> targets = new ArrayList<>();
        for (Outgoing o : chunk) {
            for (Device device : o.devices()) {
                messages.add(new PushMessage(device.token(), o.content().title(), o.content().body(), data(o)));
                owners.add(o);
                targets.add(device);
            }
        }
        PushResult result = sender.send(messages);
        List<Long> ids = chunk.stream().map(o -> o.waiting().source().id()).toList();
        switch (result) {
            case PushResult.NotAccepted notAccepted -> {
                log.warn("푸시 다시 보낼 예정 ({}건): {}", ids.size(), notAccepted.reason());
                return 0;
            }
            case PushResult.Failed failed -> {
                log.warn("푸시 실패 ({}건): {}", ids.size(), failed.reason());
                tx.executeWithoutResult(s -> setStatus(ids, "FAILED"));
                return ids.size();
            }
            case PushResult.Accepted accepted -> {
                Set<Long> sent = new HashSet<>();
                List<Long> gone = new ArrayList<>();
                for (int i = 0; i < accepted.tickets().size(); i++) {
                    switch (accepted.tickets().get(i)) {
                        case OK -> sent.add(owners.get(i).waiting().source().id());
                        case DEVICE_NOT_REGISTERED -> gone.add(targets.get(i).id());
                        case ERROR -> {
                        }
                    }
                }
                List<Long> failed = ids.stream().filter(id -> !sent.contains(id)).toList();
                tx.executeWithoutResult(s -> {
                    setStatus(List.copyOf(sent), "SENT");
                    setStatus(failed, "FAILED");
                    if (!gone.isEmpty()) {
                        jdbc.sql("DELETE FROM push_devices WHERE id IN (:ids)").param("ids", gone).update();
                    }
                });
                return ids.size();
            }
        }
    }

    private static Map<String, Object> data(Outgoing o) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("notificationId", o.waiting().publicId().toString());
        NotificationContents.NotificationLink target = o.content().target();
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("kind", target.kind().name());
        if (target.clubId() != null) {
            t.put("clubId", target.clubId().toString());
        }
        if (target.reservationId() != null) {
            t.put("reservationId", target.reservationId().toString());
        }
        if (target.recurrenceId() != null) {
            t.put("recurrenceId", target.recurrenceId().toString());
        }
        if (target.postId() != null) {
            t.put("postId", target.postId().toString());
        }
        if (target.eventId() != null) {
            t.put("eventId", target.eventId().toString());
        }
        if (target.noticeId() != null) {
            t.put("noticeId", target.noticeId().toString());
        }
        data.put("target", t);
        return data;
    }

    /** 메시지 수가 Expo 한도를 넘지 않게 알림을 묶는다 (한 알림의 기기는 한 묶음에) */
    private static List<List<Outgoing>> chunks(List<Outgoing> outgoing) {
        List<List<Outgoing>> chunks = new ArrayList<>();
        List<Outgoing> current = new ArrayList<>();
        int messages = 0;
        for (Outgoing o : outgoing) {
            if (messages + o.devices().size() > PushSender.MAX_MESSAGES) {
                chunks.add(current);
                current = new ArrayList<>();
                messages = 0;
            }
            current.add(o);
            messages += o.devices().size();
        }
        if (!current.isEmpty()) {
            chunks.add(current);
        }
        return chunks;
    }

    /** 살아 있는 세션의 기기만 (로그아웃 · 재사용 감지 · 만료로 끊긴 세션은 뺀다) */
    private Map<Long, List<Device>> devices(List<Long> userIds, Instant now) {
        Map<Long, List<Device>> result = new HashMap<>();
        if (userIds.isEmpty()) {
            return result;
        }
        jdbc.sql("""
                        SELECT d.id, d.token, s.user_id
                        FROM push_devices d JOIN login_sessions s ON s.id = d.session_id
                        WHERE s.user_id IN (:users) AND s.revoked_at IS NULL AND s.expires_at > :now
                        ORDER BY d.updated_at DESC
                        """)
                .param("users", new HashSet<>(userIds))
                .param("now", Timestamp.from(now))
                .query((rs, n) -> {
                    List<Device> list = result.computeIfAbsent(rs.getLong("user_id"), k -> new ArrayList<>());
                    if (list.size() < MAX_DEVICES_PER_USER) {
                        list.add(new Device(rs.getLong("id"), rs.getString("token")));
                    }
                    return null;
                })
                .list();
        return result;
    }

    private void setStatus(List<Long> ids, String status) {
        if (!ids.isEmpty()) {
            jdbc.sql("UPDATE notifications SET push_status = :status WHERE id IN (:ids) AND push_status = 'WAITING'")
                    .param("status", status)
                    .param("ids", ids)
                    .update();
        }
    }

    private record Waiting(NotificationContents.Source source, UUID publicId, long userId, Instant createdAt,
            boolean wantsPush) {
    }

    private record Device(long id, String token) {
    }

    private record Outgoing(Waiting waiting, NotificationContents.Content content, List<Device> devices) {

        Outgoing {
            devices = List.copyOf(devices);
        }
    }
}
