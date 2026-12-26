package scene.notification;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 알림 종류별 켜기 · 끄기. 고른 것만 행이 있고, 없으면 {@link NotificationCategory#defaultEnabled}.
 * 모두 끄는 스위치({@code users.push_enabled})와 따로다: 그것이 꺼져 있으면 여기서 켜도 푸시는 가지 않는다.
 */
@Service
public class NotificationChoices {

    private final JdbcClient jdbc;
    private final Clock clock;

    NotificationChoices(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record NotificationSettings(List<NotificationChoice> items) {
    }

    public record NotificationChoice(NotificationCategory category, boolean enabled) {
    }

    @Transactional(readOnly = true)
    public NotificationSettings settings(long userId) {
        Map<NotificationCategory, Boolean> mine = of(List.of(userId)).getOrDefault(userId, Map.of());
        return new NotificationSettings(Arrays.stream(NotificationCategory.values())
                .map(c -> new NotificationChoice(c, mine.getOrDefault(c, c.defaultEnabled())))
                .toList());
    }

    /** 스크랩 마감은 동의를 받아 켜는 알림이라 마지막으로 켠 시각을 남긴다. 꺼도 지우지 않고, 켠 것을 또 켜면 그대로 */
    @Transactional
    public void choose(long userId, NotificationCategory category, boolean enabled) {
        jdbc.sql("""
                        INSERT INTO notification_choices AS c (user_id, category, enabled, agreed_at)
                        VALUES (:user, :category, :enabled, :agreedAt)
                        ON CONFLICT (user_id, category) DO UPDATE
                        SET enabled = excluded.enabled,
                            agreed_at = CASE WHEN excluded.enabled AND NOT c.enabled THEN excluded.agreed_at ELSE c.agreed_at END
                        """)
                .param("user", userId)
                .param("category", category.name())
                .param("enabled", enabled)
                .param("agreedAt", enabled && category == NotificationCategory.SCRAP_DEADLINE
                        ? Timestamp.from(clock.instant()) : null)
                .update();
    }

    /** 회원마다 고른 것. 고르지 않은 종류는 없다. 모르는 종류(서버를 되돌렸을 때)는 건너뛴다 */
    Map<Long, Map<NotificationCategory, Boolean>> of(Collection<Long> userIds) {
        Map<Long, Map<NotificationCategory, Boolean>> result = new HashMap<>();
        if (userIds.isEmpty()) {
            return result;
        }
        jdbc.sql("SELECT user_id, category, enabled FROM notification_choices WHERE user_id IN (:users) AND category IN (:known)")
                .param("users", new HashSet<>(userIds))
                .param("known", Arrays.stream(NotificationCategory.values()).map(Enum::name).toList())
                .query(rs -> {
                    result.computeIfAbsent(rs.getLong("user_id"), k -> new EnumMap<>(NotificationCategory.class))
                            .put(NotificationCategory.valueOf(rs.getString("category")), rs.getBoolean("enabled"));
                });
        return result;
    }
}
