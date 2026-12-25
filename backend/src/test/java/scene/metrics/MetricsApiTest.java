package scene.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.notification.Fixtures;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 행사 조회 세기와 주간 숫자 (FN-65). 시계는 2026-12-01 화요일 09시(서울)에서 시작한다 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class MetricsApiTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    TestTokens testTokens;
    @Autowired
    MutableClock clock;
    @Autowired
    WeeklyMetricsJob job;

    private Fixtures fixtures;
    private Person admin;

    @BeforeEach
    void setUp() {
        fixtures = new Fixtures(jdbc, tx);
        admin = admin("관리자");
    }

    @AfterEach
    void deleteSchools() {
        jdbc.execute("TRUNCATE clubs CASCADE");
        jdbc.update("DELETE FROM schools WHERE name LIKE 'T-%'");
    }

    // ── 조회 세기 ──

    @Test
    void 비로그인도_세고_학교를_비교할_수_있을_때만_다른_학교를_센다() throws Exception {
        long home = school("T-우리대");
        long away = school("T-다른대");
        Person host = person("주최");
        Person same = person("같은학교");
        Person other = person("다른학교");
        Person none = person("동아리없음");
        long hostClub = clubAt("주최크루", host, home);
        clubAt("같은크루", same, home);
        clubAt("다른크루", other, away);
        long event = event(host.id(), hostClub, "PUBLISHED", clock.instant());

        mockMvc.perform(post(views(event))).andExpect(status().isNoContent());
        for (Person viewer : List.of(same, other, none)) {
            as(viewer, post(views(event))).andExpect(status().isNoContent());
        }
        assertThat(stats(event)).containsEntry("views", 4).containsEntry("comparable_views", 2)
                .containsEntry("cross_school_views", 1).containsEntry("link_opens", 0);

        // 두 학교에 다 있으면 같은 학교로 본다
        fixtures.join(hostClub, other.id());
        as(other, post(views(event)));
        assertThat(stats(event)).containsEntry("comparable_views", 3).containsEntry("cross_school_views", 1);
        // 주최 동아리가 없는 행사는 비교하지 않는다
        long personal = event(host.id(), null, "CANCELED", clock.instant());
        as(other, post(views(personal)));
        assertThat(stats(personal)).containsEntry("views", 1).containsEntry("comparable_views", 0);
    }

    @Test
    void 볼_수_없는_행사와_관리자와_시험_계정과_로봇은_세지_않는다() throws Exception {
        Person host = person("주최");
        long shown = event(host.id(), null, "PUBLISHED", clock.instant());
        long review = event(host.id(), null, "REVIEW", clock.instant());
        long deleted = event(host.id(), null, "PUBLISHED", clock.instant());
        jdbc.update("UPDATE events SET deleted_at = now() WHERE id = ?", deleted);
        Person test = person("시험");
        jdbc.update("UPDATE users SET is_test = true WHERE id = ?", test.id());

        for (String path : List.of(views(review), views(deleted), "/events/" + UUID.randomUUID() + "/views",
                links(review), links(deleted))) {
            mockMvc.perform(post(path)).andExpect(status().isNoContent());
        }
        for (Person skipped : List.of(admin, test)) {
            as(skipped, post(views(shown))).andExpect(status().isNoContent());
            as(skipped, post(links(shown))).andExpect(status().isNoContent());
        }
        mockMvc.perform(post(views(shown)).header(HttpHeaders.USER_AGENT, "Mozilla/5.0 (compatible; Googlebot/2.1)"))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_view_stats", Long.class)).isZero();
    }

    @Test
    void 날짜는_서울_자정에_바뀌고_링크_열기는_따로_센다() throws Exception {
        long event = event(person("주최").id(), null, "PUBLISHED", clock.instant());
        mockMvc.perform(post(links(event))).andExpect(status().isNoContent());
        mockMvc.perform(post(views(event)));
        clock.advance(Duration.ofHours(15));
        mockMvc.perform(post(views(event)));

        assertThat(jdbc.queryForList("SELECT day::text || ':' || views || ':' || link_opens FROM event_view_stats ORDER BY day",
                String.class)).containsExactly("2026-12-01:1:1", "2026-12-02:1:0");
    }

    // ── 주간 숫자 ──

    @Test
    void 한_주의_숫자를_관리자와_시험_계정을_빼고_센다() throws Exception {
        Instant now = clock.instant();
        Person a = person("가가");
        Person b = person("나나");
        Person test = person("시험");
        jdbc.update("UPDATE users SET is_test = true WHERE id = ?", test.id());
        jdbc.update("UPDATE users SET created_at = ?", Timestamp.from(now));
        jdbc.update("UPDATE users SET created_at = ? WHERE id = ?", Timestamp.from(now.minus(Duration.ofDays(7))), b.id());
        long clubA = fixtures.club("가크루", a.id());
        long clubB = fixtures.club("나크루", b.id());
        long clubTest = fixtures.club("시험크루", test.id());
        // 가크루: 이번 주 확정 예약 2 · 다음 주 1 · 취소 1. 나크루: 지운 글 하나. 시험크루: 예약 하나
        long room = fixtures.resource(clubA, "연습실");
        fixtures.reservation(clubA, room, a.id(), now.plus(Duration.ofHours(1)));
        fixtures.reservation(clubA, room, a.id(), now.plus(Duration.ofHours(3)));
        fixtures.reservation(clubA, room, a.id(), now.plus(Duration.ofDays(7)));
        jdbc.update("UPDATE reservations SET status = 'CANCELED', end_reason = 'CANCELED_BY_OWNER' WHERE id = ?",
                fixtures.reservation(clubA, room, a.id(), now.plus(Duration.ofHours(5))));
        fixtures.reservation(clubTest, fixtures.resource(clubTest, "연습실"), test.id(), now.plus(Duration.ofHours(1)));
        jdbc.update("""
                INSERT INTO posts (club_id, author_user_id, kind, title, body, created_at, deleted_at, deleted_by_user_id)
                VALUES (?, ?, 'POST', '글', '글', ?, now(), ?)""", clubB, b.id(), Timestamp.from(now), b.id());
        // 직접 올린 행사 1 · 모은 행사 1 · 지운 행사 1, 신청하고 취소한 뒤 다시 신청 = 1
        long event = event(a.id(), clubA, "PUBLISHED", now);
        jdbc.update("UPDATE events SET host_name = '주최팀', source_checked_on = CURRENT_DATE, apply_method = 'EXTERNAL', external_url = 'https://example.test/p' WHERE id = ?", event(admin.id(), null, "PUBLISHED", now));
        jdbc.update("UPDATE events SET deleted_at = now() WHERE id = ?", event(a.id(), null, "PUBLISHED", now));
        long ticket = jdbc.queryForObject("""
                INSERT INTO event_ticket_types (event_id, position, name, price, applied_count) VALUES (?, 0, '일반', 0, 1)
                RETURNING id""", Long.class, event);
        jdbc.update("""
                INSERT INTO event_applications (event_id, ticket_type_id, user_id, price, consent_version, applied_at, status,
                                                cancel_reason, canceled_at)
                VALUES (?, ?, ?, 0, '1', ?, 'CANCELED', 'SELF', ?)""", event, ticket, b.id(), Timestamp.from(now), Timestamp.from(now));
        jdbc.update("""
                INSERT INTO event_applications (event_id, ticket_type_id, user_id, price, consent_version, applied_at)
                VALUES (?, ?, ?, 0, '1', ?)""", event, ticket, b.id(), Timestamp.from(now));

        as(admin, get("/admin/metrics")).andExpect(status().isOk())
                .andExpect(jsonPath("$.week").value("2026-11-30"))
                .andExpect(jsonPath("$.firstWeek").value("2026-11-23"))
                .andExpect(jsonPath("$.finished").value(false))
                .andExpect(jsonPath("$.previous").doesNotExist())
                .andExpect(jsonPath("$.totalMembers").value(2))
                .andExpect(jsonPath("$.totalClubs").value(2))
                .andExpect(jsonPath("$.numbers.activeMembers").value(2))
                .andExpect(jsonPath("$.numbers.newMembers").value(1))
                .andExpect(jsonPath("$.numbers.activeClubs").value(2))
                .andExpect(jsonPath("$.numbers.reservations").value(2))
                .andExpect(jsonPath("$.numbers.hostedEvents").value(1))
                .andExpect(jsonPath("$.numbers.collectedEvents").value(1))
                .andExpect(jsonPath("$.numbers.applications").value(1))
                .andExpect(jsonPath("$.numbers.views").doesNotExist());

        mockMvc.perform(post(views(event)));
        as(admin, get("/admin/metrics")).andExpect(jsonPath("$.numbers.views").value(1))
                .andExpect(jsonPath("$.numbers.comparableViews").value(0))
                .andExpect(jsonPath("$.numbers.linkOpens").value(0));
    }

    @Test
    void 월요일에_지난주_활동_회원을_한_번_저장하고_놓친_주는_비워_둔다() throws Exception {
        Person a = person("가가");
        person("나나");
        jdbc.update("UPDATE users SET created_at = ?", Timestamp.from(clock.instant()));
        // 12월 7일 월요일 00:05. '나'는 그 사이 이미 다시 와서 지난주에서 빠진다
        clock.advance(Duration.between(clock.instant(), Instant.parse("2026-12-06T15:05:00Z")));
        testTokens.again(a.login(), ClientType.APP);
        jdbc.update("UPDATE login_sessions SET refreshed_at = ? WHERE user_id = (SELECT id FROM users WHERE nickname = '나나')",
                Timestamp.from(clock.instant()));
        job.run();
        testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        clock.advance(Duration.ofHours(1));
        job.run();
        assertThat(jdbc.queryForList("SELECT week_start::text || ':' || value FROM weekly_metrics", String.class))
                .containsExactly("2026-11-30:1");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM batch_runs WHERE job = 'weekly-metrics'", Long.class)).isEqualTo(1);

        Person fresh = new Person(testTokens.again(admin.login(), ClientType.APP), admin.id());
        as(fresh, get("/admin/metrics").param("week", "2026-11-30")).andExpect(status().isOk())
                .andExpect(jsonPath("$.finished").value(true))
                .andExpect(jsonPath("$.numbers.activeMembers").value(1))
                .andExpect(jsonPath("$.previous.activeMembers").doesNotExist())
                .andExpect(jsonPath("$.previous.newMembers").value(0));
    }

    @Test
    void 월요일이_아니거나_앞으로_올_주는_400이고_관리자만_본다() throws Exception {
        for (String week : List.of("2026-12-01", "2026-12-07", "어제")) {
            as(admin, get("/admin/metrics").param("week", week)).andExpect(status().isBadRequest());
        }
        as(person("회원"), get("/admin/metrics")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/metrics")).andExpect(status().isUnauthorized());
    }

    private long school(String name) {
        return jdbc.queryForObject("INSERT INTO schools (name, region) VALUES (?, 'SEOUL') RETURNING id", Long.class, name);
    }

    private long clubAt(String name, Person owner, long school) {
        long club = fixtures.club(name, owner.id());
        jdbc.update("UPDATE clubs SET type = 'CLUB', school_id = ? WHERE id = ?", school, club);
        return club;
    }

    private long event(long creator, Long club, String status, Instant publishedAt) {
        Timestamp starts = Timestamp.from(clock.instant().plus(Duration.ofDays(3)));
        return jdbc.queryForObject("""
                INSERT INTO events (created_by_user_id, host_club_id, status, kind, title, starts_at, ends_at, region, place_name,
                                    address, paid, apply_method, published_at, canceled_at)
                VALUES (?, ?, ?, 'JAM', '행사', ?, ?, 'SEOUL', '장소', '주소', false, 'IN_APP', ?, ?) RETURNING id""", Long.class,
                creator, club, status, starts, Timestamp.from(starts.toInstant().plus(Duration.ofHours(2))),
                status.equals("REVIEW") ? null : Timestamp.from(publishedAt),
                status.equals("CANCELED") ? Timestamp.from(publishedAt) : null);
    }

    private String views(long event) {
        return "/events/" + eventId(event) + "/views";
    }

    private String links(long event) {
        return "/events/" + eventId(event) + "/link-opens";
    }

    private UUID eventId(long event) {
        return jdbc.queryForObject("SELECT public_id FROM events WHERE id = ?", UUID.class, event);
    }

    private Map<String, Object> stats(long event) {
        return jdbc.queryForMap("SELECT * FROM event_view_stats WHERE event_id = ?", event);
    }

    private Person person(String nickname) {
        return person(nickname, UserStatus.ACTIVE);
    }

    private Person person(String nickname, UserStatus status) {
        TestTokens.Login login = testTokens.login(status, ClientType.APP);
        jdbc.update("UPDATE users SET nickname = ? WHERE public_id = ?", nickname, login.userPublicId());
        return new Person(login, jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, login.userPublicId()));
    }

    private Person admin(String nickname) {
        Person person = person(nickname);
        jdbc.update("INSERT INTO service_admins (user_id) VALUES (?)", person.id());
        return person;
    }

    private ResultActions as(Person who, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + who.login().accessToken()));
    }

    private record Person(TestTokens.Login login, long id) {
    }
}
