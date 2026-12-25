package scene.metrics;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.RequiresServiceAdmin;
import scene.common.time.SceneTime;

/**
 * 주간 숫자 (FN-65). 한 주는 서울 월요일 0시부터 일요일까지. 이름은 하나도 싣지 않는다.
 *
 * <p>활동 회원만 저장한 값을 쓰고({@link WeeklyMetricsJob}), 나머지는 원래 표에서 그때 센다.
 * 서비스 관리자와 시험 계정이 한 일은 뺀다. 빼는 기준은 지금 관리자인지다.
 */
@Service
public class WeeklyMetrics {

    static final String ACTIVE_MEMBERS = "ACTIVE_MEMBERS";

    /** 지표에서 빼는 회원의 내부 번호 */
    private static final String SKIPPED = "(SELECT id FROM users WHERE is_test UNION SELECT user_id FROM service_admins)";

    private final JdbcClient jdbc;
    private final Clock clock;

    WeeklyMetrics(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * @param week 그 주 월요일
     * @param firstWeek 첫 회원이 가입한 주 (더 앞은 볼 것이 없다)
     * @param totalMembers 지금 활동 중인 회원 · 지우지 않은 동아리
     * @param previous 앞 주. 끝나지 않은 주에는 없다 (덜 찬 주와 비교하면 늘 줄어 보인다)
     */
    public record WeeklyReport(LocalDate week, LocalDate firstWeek, boolean finished, int totalMembers, int totalClubs,
            WeeklyNumbers numbers, @Nullable WeeklyNumbers previous) {
    }

    /**
     * @param activeMembers 저장하지 못한 지난주면 없음
     * @param views 그 주에 쌓인 조회 기록이 하나도 없으면 네 숫자 모두 없음 (0과 다르다)
     */
    public record WeeklyNumbers(@Nullable Integer activeMembers, int newMembers, int activeClubs, int reservations,
            int hostedEvents, int collectedEvents, int applications, @Nullable Integer views,
            @Nullable Integer comparableViews, @Nullable Integer crossSchoolViews, @Nullable Integer linkOpens) {
    }

    /** @param week 비우면 이번 주 */
    @RequiresServiceAdmin
    @Transactional(readOnly = true)
    public WeeklyReport report(@Nullable LocalDate week) {
        LocalDate thisWeek = mondayOf(SceneTime.date(clock.instant()));
        LocalDate wanted = week == null ? thisWeek : week;
        if (wanted.getDayOfWeek() != DayOfWeek.MONDAY || wanted.isAfter(thisWeek)) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        boolean finished = wanted.isBefore(thisWeek);
        Timestamp first = jdbc.sql("SELECT min(created_at) AS first FROM users")
                .query((rs, n) -> rs.getTimestamp("first"))
                .single();
        return new WeeklyReport(wanted, mondayOf(SceneTime.date(first.toInstant())), finished,
                count("SELECT count(*) FROM users WHERE status = 'ACTIVE' AND id NOT IN " + SKIPPED),
                count("""
                        SELECT count(*) FROM clubs c JOIN users u ON u.id = c.owner_user_id
                        WHERE c.deleted_at IS NULL AND NOT u.is_test
                        """),
                numbers(wanted, finished), finished ? numbers(wanted.minusWeeks(1), true) : null);
    }

    private WeeklyNumbers numbers(LocalDate week, boolean finished) {
        Integer active = finished ? jdbc.sql("SELECT value FROM weekly_metrics WHERE week_start = :week AND metric = :metric")
                .param("week", week)
                .param("metric", ACTIVE_MEMBERS)
                .query(Integer.class)
                .optional()
                .orElse(null) : (Integer) activeMembers(week);
        return jdbc.sql("""
                        SELECT
                          (SELECT count(*) FROM users
                           WHERE created_at >= :from AND created_at < :to AND id NOT IN SKIPPED) AS new_members,
                          (SELECT count(*) FROM (
                               SELECT club_id FROM reservations
                               WHERE kind = 'RESERVATION' AND status IN ('CONFIRMED', 'RETURNED')
                                 AND starts_at >= :from AND starts_at < :to AND owner_user_id NOT IN SKIPPED
                               UNION
                               SELECT club_id FROM posts
                               WHERE created_at >= :from AND created_at < :to AND author_user_id NOT IN SKIPPED) c) AS active_clubs,
                          (SELECT count(*) FROM reservations r JOIN resources s ON s.id = r.resource_id AND s.kind = 'SPACE'
                           WHERE r.kind = 'RESERVATION' AND r.status = 'CONFIRMED'
                             AND r.starts_at >= :from AND r.starts_at < :to AND r.owner_user_id NOT IN SKIPPED) AS reservations,
                          (SELECT count(*) FROM events
                           WHERE published_at >= :from AND published_at < :to AND deleted_at IS NULL
                             AND host_name IS NULL AND created_by_user_id NOT IN SKIPPED) AS hosted_events,
                          (SELECT count(*) FROM events
                           WHERE published_at >= :from AND published_at < :to AND deleted_at IS NULL
                             AND host_name IS NOT NULL) AS collected_events,
                          (SELECT count(DISTINCT (event_id, user_id)) FROM event_applications
                           WHERE applied_at >= :from AND applied_at < :to AND user_id NOT IN SKIPPED) AS applications,
                          v.*
                        FROM (SELECT sum(views)::int AS views, sum(comparable_views)::int AS comparable,
                                     sum(cross_school_views)::int AS cross_school, sum(link_opens)::int AS link_opens
                              FROM event_view_stats WHERE day >= :week AND day < :nextWeek) v
                        """.replace("SKIPPED", SKIPPED))
                .param("from", start(week))
                .param("to", start(week.plusWeeks(1)))
                .param("week", week)
                .param("nextWeek", week.plusWeeks(1))
                .query((rs, n) -> new WeeklyNumbers(active, rs.getInt("new_members"), rs.getInt("active_clubs"),
                        rs.getInt("reservations"), rs.getInt("hosted_events"), rs.getInt("collected_events"),
                        rs.getInt("applications"), rs.getObject("views", Integer.class),
                        rs.getObject("comparable", Integer.class), rs.getObject("cross_school", Integer.class),
                        rs.getObject("link_opens", Integer.class)))
                .single();
    }

    /**
     * 그 주에 로그인했거나 로그인한 채로 쓴 회원. {@code refreshed_at}은 덮어쓰는 값이라, 다음 주에 다시 온 회원은
     * 늦게 셀수록 빠진다 (실제보다 적게만 나온다)
     */
    private int activeMembers(LocalDate week) {
        return jdbc.sql("""
                        SELECT count(DISTINCT user_id) FROM login_sessions
                        WHERE refreshed_at >= :from AND refreshed_at < :to AND user_id NOT IN SKIPPED
                        """.replace("SKIPPED", SKIPPED))
                .param("from", start(week))
                .param("to", start(week.plusWeeks(1)))
                .query(Integer.class)
                .single();
    }

    /** 막 끝난 주의 활동 회원을 저장한다. 이미 있으면 그대로 */
    @Transactional
    int saveLastWeek() {
        LocalDate week = mondayOf(SceneTime.date(clock.instant())).minusWeeks(1);
        boolean saved = jdbc.sql("SELECT EXISTS (SELECT 1 FROM weekly_metrics WHERE week_start = :week AND metric = :metric)")
                .param("week", week)
                .param("metric", ACTIVE_MEMBERS)
                .query(Boolean.class)
                .single();
        return saved ? 0 : jdbc.sql("""
                        INSERT INTO weekly_metrics (week_start, metric, value) VALUES (:week, :metric, :value)
                        ON CONFLICT (week_start, metric) DO NOTHING
                        """)
                .param("week", week)
                .param("metric", ACTIVE_MEMBERS)
                .param("value", activeMembers(week))
                .update();
    }

    private int count(String sql) {
        return jdbc.sql(sql).query(Integer.class).single();
    }

    private static LocalDate mondayOf(LocalDate date) {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private static Timestamp start(LocalDate date) {
        Instant at = SceneTime.startOf(date);
        return Timestamp.from(at);
    }
}
