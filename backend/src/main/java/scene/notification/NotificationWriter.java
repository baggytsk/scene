package scene.notification;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import scene.block.UserBlocks;

/**
 * 알림함에 알림 행을 쓴다. 상태를 바꾸는 트랜잭션 안에서 부르므로, 그 일이 되돌려지면 알림도 남지 않는다.
 * 같은 알림은 중복 방지 키로 한 번만 생긴다 (다시 시도 · 겹친 실행).
 */
@Service
public class NotificationWriter {

    /** 받는 사람이 그 일을 한 사람을 차단했으면 보내지 않는 알림 */
    private static final Set<NotificationType> FROM_PEOPLE = EnumSet.of(NotificationType.POST_COMMENTED,
            NotificationType.COMMENT_REPLIED, NotificationType.EVENT_COMMENTED, NotificationType.EVENT_COMMENT_REPLIED);

    private final JdbcClient jdbc;
    private final UserBlocks blocks;
    private final Clock clock;

    NotificationWriter(JdbcClient jdbc, UserBlocks blocks, Clock clock) {
        this.jdbc = jdbc;
        this.blocks = blocks;
        this.clock = clock;
    }

    /**
     * @param subjectUserId 알림이 말하는 사람 (신청자 등). 같은 순간 여러 사람의 일이 하나로 묶이지 않게 키에 넣는다
     * @param actorUserId   그 일을 한 사람. 시스템이면 빈 값
     * @param basis         같은 일을 가르는 기준 시각 (예: 신청 시각)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void write(Collection<Long> recipients, NotificationType type, NotificationTarget target,
            @Nullable Long subjectUserId, @Nullable Long actorUserId, Instant basis) {
        insert(recipients, type, target, subjectUserId, actorUserId, basis, false);
    }

    /**
     * 읽음으로 쓴다. 제때 푸시로 알리는 것이 목적인 알림(예약 10분 전)이 알림함의 안 읽은 수를 덮지 않게.
     * 푸시는 똑같이 간다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void writeAsRead(Collection<Long> recipients, NotificationType type, NotificationTarget target,
            Instant basis) {
        insert(recipients, type, target, null, null, basis, true);
    }

    /** 활동 회원 전원에게 (중요 서비스 공지). 회원 수만큼 되풀이하지 않고 한 번에 쓴다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void writeToAllActive(NotificationType type, NotificationTarget target, Instant basis) {
        jdbc.sql("""
                        INSERT INTO notifications (user_id, type, target_type, target_id, dedupe_key, created_at)
                        SELECT u.id, :type, :targetType, :targetId, :keyHead || u.id || :keyTail, :now
                        FROM users u WHERE u.status = 'ACTIVE'
                        ORDER BY u.id
                        ON CONFLICT (dedupe_key) DO NOTHING
                        """)
                .param("type", type.name())
                .param("targetType", target.kind().name())
                .param("targetId", target.id())
                .param("keyHead", type + ":" + target.kind() + ":" + target.id() + ":-:")
                .param("keyTail", ":" + basis.getEpochSecond())
                .param("now", Timestamp.from(clock.instant()))
                .update();
    }

    private void insert(Collection<Long> recipients, NotificationType type, NotificationTarget target,
            @Nullable Long subjectUserId, @Nullable Long actorUserId, Instant basis, boolean read) {
        Timestamp now = Timestamp.from(clock.instant());
        Set<Long> blockers = actorUserId != null && FROM_PEOPLE.contains(type)
                ? blocks.blockersOf(actorUserId, recipients) : Set.of();
        for (Long recipient : recipients) {
            if (blockers.contains(recipient)) {
                continue;
            }
            jdbc.sql("""
                            INSERT INTO notifications (user_id, type, target_type, target_id, actor_user_id, dedupe_key,
                                                       read_at, created_at)
                            VALUES (:user, :type, :targetType, :targetId, :actor, :key, :readAt, :now)
                            ON CONFLICT (dedupe_key) DO NOTHING
                            """)
                    .param("user", recipient)
                    .param("type", type.name())
                    .param("targetType", target.kind().name())
                    .param("targetId", target.id())
                    .param("actor", actorUserId)
                    .param("key", dedupeKey(type, target, subjectUserId, recipient, basis))
                    .param("readAt", read ? now : null)
                    .param("now", now)
                    .update();
        }
    }

    static String dedupeKey(NotificationType type, NotificationTarget target, @Nullable Long subjectUserId,
            long recipient, Instant basis) {
        return type + ":" + target.kind() + ":" + target.id() + ":" + (subjectUserId == null ? "-" : subjectUserId)
                + ":" + recipient + ":" + basis.getEpochSecond();
    }
}
