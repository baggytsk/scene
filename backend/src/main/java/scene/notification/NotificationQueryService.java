package scene.notification;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.web.IdCursor;

/**
 * 내 알림함 (FN-6). 최근 90일, 내부 번호 내림차순. 누른 알림 하나만 읽음으로 하거나, 모두 읽음을
 * 누르면 그때 맨 위 알림까지 읽음으로 한다 (열어 둔 사이 새로 온 알림은 그대로).
 */
@Service
public class NotificationQueryService {

    /** 알림함 보관 기간. 정리 작업과 같은 기준으로 읽는다 */
    public static final Duration KEEP = Duration.ofDays(90);
    static final int PAGE_SIZE = 20;

    private final JdbcClient jdbc;
    private final NotificationContents contents;
    private final Clock clock;

    NotificationQueryService(JdbcClient jdbc, NotificationContents contents, Clock clock) {
        this.jdbc = jdbc;
        this.contents = contents;
        this.clock = clock;
    }

    public record NotificationItem(UUID id, NotificationType type, boolean read, Instant createdAt, String title, String body,
            NotificationContents.@Nullable NotificationClub club, NotificationContents.@Nullable NotificationLink target) {
    }

    /** @param unreadCount 90일 안 안 읽은 알림 수 (커서와 상관없이 전체) */
    public record NotificationPage(List<NotificationItem> items, @Nullable String nextCursor, int unreadCount) {
    }

    @Transactional(readOnly = true)
    public NotificationPage list(long userId, @Nullable String cursor) {
        Long before = cursor == null ? null : IdCursor.decode(cursor);
        Timestamp since = Timestamp.from(clock.instant().minus(KEEP));
        List<Row> rows = jdbc.sql("""
                        SELECT id, public_id, type, target_type, target_id, actor_user_id, read_at, created_at
                        FROM notifications
                        WHERE user_id = :user AND created_at > :since AND (CAST(:before AS bigint) IS NULL OR id < :before)
                          AND {known}
                        ORDER BY id DESC
                        LIMIT :limit
                        """.replace("{known}", NotificationContents.KNOWN))
                .param("user", userId)
                .param("since", since)
                .param("before", before)
                .param("limit", PAGE_SIZE + 1)
                .query((rs, n) -> new Row(new NotificationContents.Source(rs.getLong("id"),
                        NotificationType.valueOf(rs.getString("type")),
                        NotificationTarget.Kind.valueOf(rs.getString("target_type")), rs.getLong("target_id"),
                        rs.getObject("actor_user_id", Long.class)),
                        rs.getObject("public_id", UUID.class), rs.getTimestamp("read_at") != null,
                        rs.getTimestamp("created_at").toInstant()))
                .list();
        int size = Math.min(rows.size(), PAGE_SIZE);
        List<Row> page = rows.subList(0, size);
        Map<Long, NotificationContents.Content> texts = contents.of(page.stream().map(Row::source).toList());
        List<NotificationItem> items = page.stream().map(row -> {
            NotificationContents.Content c = texts.get(row.source().id());
            return new NotificationItem(row.publicId(), row.source().type(), row.read(), row.createdAt(), c.title(), c.body(),
                    c.club(), c.target());
        }).toList();
        String next = rows.size() > PAGE_SIZE ? IdCursor.encode(page.get(size - 1).source().id()) : null;
        int unread = jdbc.sql("""
                        SELECT count(*) FROM notifications
                        WHERE user_id = :user AND created_at > :since AND read_at IS NULL AND {known}
                        """.replace("{known}", NotificationContents.KNOWN))
                .param("user", userId)
                .param("since", since)
                .query(Integer.class)
                .single();
        return new NotificationPage(items, next, unread);
    }

    /** 그 알림과 그보다 앞선(내부 번호가 작거나 같은) 내 안 읽은 알림을 읽음으로. 내 알림이 아니면 404 */
    @Transactional
    public void readUpTo(long userId, UUID notificationId) {
        Long upTo = jdbc.sql("SELECT id FROM notifications WHERE public_id = :id AND user_id = :user")
                .param("id", notificationId)
                .param("user", userId)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.NOTIFICATION_NOT_FOUND));
        jdbc.sql("UPDATE notifications SET read_at = :now WHERE user_id = :user AND id <= :upTo AND read_at IS NULL")
                .param("now", Timestamp.from(clock.instant()))
                .param("user", userId)
                .param("upTo", upTo)
                .update();
    }

    /** 그 알림 하나만 읽음으로. 이미 읽었으면 그대로, 내 알림이 아니면 404 */
    @Transactional
    public void readOne(long userId, UUID notificationId) {
        int found = jdbc.sql("""
                        UPDATE notifications SET read_at = COALESCE(read_at, :now)
                        WHERE public_id = :id AND user_id = :user
                        """)
                .param("now", Timestamp.from(clock.instant()))
                .param("id", notificationId)
                .param("user", userId)
                .update();
        if (found == 0) {
            throw new SceneException(ErrorCode.NOTIFICATION_NOT_FOUND);
        }
    }

    private record Row(NotificationContents.Source source, UUID publicId, boolean read, Instant createdAt) {
    }
}
