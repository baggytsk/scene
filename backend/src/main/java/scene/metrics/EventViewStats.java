package scene.metrics;

import java.time.Clock;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.security.SceneAuthentication;
import scene.common.time.SceneTime;
import scene.event.NoEventManager;

/**
 * 행사 조회 수 (FN-65). 날짜 · 행사별 횟수만 쌓고 누가 봤는지는 남기지 않는다. 서비스 관리자와 시험 계정은 세지 않는다.
 * 볼 수 없는 행사(검수 중 · 반려 · 지움 · 없음)는 행을 만들지 않고, 부르는 쪽에도 알리지 않는다.
 */
@Service
public class EventViewStats {

    private final JdbcClient jdbc;
    private final Clock clock;

    EventViewStats(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** 학교 비교는 주최 동아리에 학교가 있고, 회원이 학교 있는 동아리의 활동 부원일 때만 */
    @NoEventManager("누구나 보는 공개 행사의 횟수")
    @Transactional
    public void viewed(UUID eventId, @Nullable SceneAuthentication user) {
        if (skip(user)) {
            return;
        }
        jdbc.sql("""
                        INSERT INTO event_view_stats AS s (day, event_id, views, comparable_views, cross_school_views)
                        SELECT :day, e.id, 1, CASE WHEN v.schools > 0 THEN 1 ELSE 0 END,
                               CASE WHEN v.schools > 0 AND v.same = 0 THEN 1 ELSE 0 END
                        FROM events e
                        LEFT JOIN clubs h ON h.id = e.host_club_id
                        CROSS JOIN LATERAL (
                            SELECT count(*) AS schools, count(*) FILTER (WHERE c.school_id = h.school_id) AS same
                            FROM club_memberships m JOIN clubs c ON c.id = m.club_id
                            WHERE h.school_id IS NOT NULL AND c.school_id IS NOT NULL AND c.deleted_at IS NULL
                              AND m.user_id = :viewer AND m.status = 'ACTIVE') v
                        WHERE e.public_id = :event AND e.deleted_at IS NULL AND e.status IN ('PUBLISHED', 'CANCELED')
                        ON CONFLICT (day, event_id) DO UPDATE
                        SET views = s.views + 1, comparable_views = s.comparable_views + excluded.comparable_views,
                            cross_school_views = s.cross_school_views + excluded.cross_school_views
                        """)
                .param("day", SceneTime.date(clock.instant()))
                .param("viewer", user == null ? 0L : user.userId())
                .param("event", eventId)
                .update();
    }

    @NoEventManager("누구나 보는 공개 행사의 횟수")
    @Transactional
    public void linkOpened(UUID eventId, @Nullable SceneAuthentication user) {
        if (skip(user)) {
            return;
        }
        jdbc.sql("""
                        INSERT INTO event_view_stats AS s (day, event_id, link_opens)
                        SELECT :day, e.id, 1 FROM events e
                        WHERE e.public_id = :event AND e.deleted_at IS NULL AND e.status IN ('PUBLISHED', 'CANCELED')
                        ON CONFLICT (day, event_id) DO UPDATE SET link_opens = s.link_opens + 1
                        """)
                .param("day", SceneTime.date(clock.instant()))
                .param("event", eventId)
                .update();
    }

    private boolean skip(@Nullable SceneAuthentication user) {
        return user != null && (user.serviceAdmin() || jdbc.sql("SELECT is_test FROM users WHERE id = :user")
                .param("user", user.userId())
                .query(Boolean.class)
                .single());
    }
}
