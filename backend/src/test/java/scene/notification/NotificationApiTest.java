package scene.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 알림함 읽기 · 읽음 · 푸시 기기 · 알림 설정. 진짜 토큰 · 필터 체인 · DB */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class, TestTokens.class})
@TruncateTables
@ExtendWith(MutableClock.Reset.class)
class NotificationApiTest {

    static final String TOKEN = "ExponentPushToken[abcDEF123_-]";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    MutableClock clock;

    @Autowired
    TestTokens testTokens;

    @Autowired
    NotificationWriter writer;

    // ── 알림함 ──

    @Test
    void 최신순으로_문구와_갈_곳이_오고_안_읽은_수가_온다() throws Exception {
        TestTokens.Login me = login();
        TestTokens.Login applicant = login();
        Fixtures f = fixtures();
        long club = f.club("우리크루", userId(me));
        long reservation = f.reservation(club, f.resource(club, "큰방"), userId(me),
                Instant.parse("2026-12-14T10:00:00Z"));
        write(userId(me), NotificationType.CLUB_APPLIED, NotificationTarget.club(club), userId(applicant), 1);
        write(userId(me), NotificationType.RESERVATION_CONFIRMED, NotificationTarget.reservation(reservation), null, 2);

        String nickname = jdbc.queryForObject("SELECT nickname FROM users WHERE id = ?", String.class,
                userId(applicant));
        authed(get("/me/notifications"), me)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(2))
                .andExpect(jsonPath("$.nextCursor").isEmpty())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].type").value("RESERVATION_CONFIRMED"))
                .andExpect(jsonPath("$.items[0].title").value("우리크루"))
                .andExpect(jsonPath("$.items[0].body").value("큰방 12/14(월) 19:00 예약이 확정됐어요"))
                .andExpect(jsonPath("$.items[0].target.kind").value("RESERVATION"))
                .andExpect(jsonPath("$.items[0].target.reservationId").isString())
                .andExpect(jsonPath("$.items[0].read").value(false))
                .andExpect(jsonPath("$.items[1].body").value(nickname + "님이 가입을 신청했어요"))
                .andExpect(jsonPath("$.items[1].target.kind").value("CLUB_APPLICATIONS"))
                .andExpect(jsonPath("$.items[1].club.name").value("우리크루"));
    }

    @Test
    void 지운_동아리_알림은_갈_곳이_없고_남의_알림과_90일_지난_알림은_안_보인다() throws Exception {
        TestTokens.Login me = login();
        TestTokens.Login other = login();
        Fixtures f = fixtures();
        long gone = f.club("없는크루", userId(other));
        jdbc.update("UPDATE clubs SET deleted_at = now(), owner_user_id = NULL, owner_status = NULL WHERE id = ?",
                gone);
        write(userId(me), NotificationType.CLUB_REJECTED, NotificationTarget.club(gone), userId(me), 1);
        write(userId(other), NotificationType.CLUB_APPROVED, NotificationTarget.club(gone), userId(other), 2);
        jdbc.update("""
                INSERT INTO notifications (user_id, type, target_type, target_id, dedupe_key, created_at)
                VALUES (?, 'CLUB_APPROVED', 'CLUB', ?, 'old', ?)""", userId(me), gone,
                Timestamp.from(clock.instant().minus(Duration.ofDays(91))));

        authed(get("/me/notifications"), me)
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].title").value("SCENE"))
                .andExpect(jsonPath("$.items[0].body").value("가입 신청이 거절됐어요"))
                .andExpect(jsonPath("$.items[0].target").isEmpty())
                .andExpect(jsonPath("$.items[0].club").isEmpty())
                .andExpect(jsonPath("$.unreadCount").value(1));
    }

    @Test
    void 모르는_종류나_대상의_알림은_목록과_안_읽은_수에서_빠진다() throws Exception {
        TestTokens.Login me = login();
        long club = fixtures().club("크루", userId(me));
        for (int i = 1; i <= 3; i++) {
            write(userId(me), NotificationType.CLUB_APPROVED, NotificationTarget.club(club), userId(me), i);
        }
        List<Long> ids = jdbc.queryForList("SELECT id FROM notifications ORDER BY id", Long.class);
        jdbc.update("UPDATE notifications SET type = 'FROM_NEWER_SERVER' WHERE id = ?", ids.get(0));
        jdbc.update("UPDATE notifications SET target_type = 'NEW_TARGET' WHERE id = ?", ids.get(2));

        authed(get("/me/notifications"), me)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.unreadCount").value(1));
    }

    @Test
    void 스무_개씩_커서로_넘긴다() throws Exception {
        TestTokens.Login me = login();
        long club = fixtures().club("크루", userId(me));
        for (int i = 0; i < 25; i++) {
            write(userId(me), NotificationType.CLUB_APPROVED, NotificationTarget.club(club), userId(me), i);
        }
        String first = body(authed(get("/me/notifications"), me).andExpect(jsonPath("$.items.length()").value(20)));
        String cursor = JsonPath.read(first, "$.nextCursor");
        authed(get("/me/notifications").param("cursor", cursor), me)
                .andExpect(jsonPath("$.items.length()").value(5))
                .andExpect(jsonPath("$.nextCursor").isEmpty());
        expectProblem(authed(get("/me/notifications").param("cursor", "!!"), me), 400, "VALIDATION_FAILED");
    }

    @Test
    void 읽음은_그_알림까지만이고_뒤에_온_알림과_남의_알림은_그대로() throws Exception {
        TestTokens.Login me = login();
        TestTokens.Login other = login();
        long club = fixtures().club("크루", userId(me));
        write(userId(me), NotificationType.CLUB_APPROVED, NotificationTarget.club(club), userId(me), 1);
        write(userId(me), NotificationType.CLUB_REJECTED, NotificationTarget.club(club), userId(me), 2);
        write(userId(other), NotificationType.CLUB_APPROVED, NotificationTarget.club(club), userId(other), 3);
        String top = JsonPath.read(body(authed(get("/me/notifications"), me)), "$.items[0].id");
        write(userId(me), NotificationType.CLUB_EXPIRED, NotificationTarget.club(club), userId(me), 4);

        authed(post("/me/notifications/read").contentType(MediaType.APPLICATION_JSON)
                .content("{\"upTo\":\"" + top + "\"}"), me).andExpect(status().isNoContent());

        assertThat(jdbc.queryForList("SELECT type FROM notifications WHERE user_id = ? AND read_at IS NULL",
                String.class, userId(me))).containsExactly("CLUB_EXPIRED");
        assertThat(count("notifications WHERE user_id = " + userId(other) + " AND read_at IS NULL")).isEqualTo(1);

        String othersId = jdbc.queryForObject("SELECT public_id::text FROM notifications WHERE user_id = ?",
                String.class, userId(other));
        expectProblem(authed(post("/me/notifications/read").contentType(MediaType.APPLICATION_JSON)
                .content("{\"upTo\":\"" + othersId + "\"}"), me), 404, "NOTIFICATION_NOT_FOUND");
    }

    @Test
    void 로그인_없으면_401_정지_회원은_403() throws Exception {
        mockMvc.perform(get("/me/notifications")).andExpect(status().isUnauthorized());
        TestTokens.Login suspended = testTokens.login(UserStatus.SUSPENDED, ClientType.APP);
        expectProblem(authed(get("/me/notifications"), suspended), 403, "ACCOUNT_SUSPENDED");
        expectProblem(device(suspended, TOKEN, "IOS"), 403, "ACCOUNT_SUSPENDED");
    }

    // ── 푸시 기기 ──

    @Test
    void 기기는_세션마다_하나이고_다시_등록하면_바뀐다() throws Exception {
        TestTokens.Login me = login();
        device(me, TOKEN, "IOS").andExpect(status().isNoContent());
        device(me, "ExponentPushToken[second]", "IOS").andExpect(status().isNoContent());

        assertThat(jdbc.queryForList("SELECT token FROM push_devices", String.class))
                .containsExactly("ExponentPushToken[second]");
        assertThat(jdbc.queryForObject("""
                SELECT s.public_id FROM push_devices d JOIN login_sessions s ON s.id = d.session_id""", UUID.class))
                .isEqualTo(me.sessionPublicId());

        authed(delete("/me/push-device"), me).andExpect(status().isNoContent());
        authed(delete("/me/push-device"), me).andExpect(status().isNoContent());
        assertThat(count("push_devices")).isZero();
    }

    @Test
    void 같은_폰에서_다른_계정으로_로그인하면_토큰이_옮겨진다() throws Exception {
        TestTokens.Login first = login();
        TestTokens.Login second = login();
        device(first, TOKEN, "ANDROID");
        device(second, TOKEN, "ANDROID");

        assertThat(jdbc.queryForObject("""
                SELECT s.public_id FROM push_devices d JOIN login_sessions s ON s.id = d.session_id""", UUID.class))
                .isEqualTo(second.sessionPublicId());
    }

    @Test
    void 토큰_형식이나_기기_종류가_틀리면_400() throws Exception {
        TestTokens.Login me = login();
        expectProblem(device(me, "fcm-token", "IOS"), 400, "VALIDATION_FAILED");
        expectProblem(device(me, TOKEN, "WEB"), 400, "MALFORMED_REQUEST");
    }

    @Test
    void 로그아웃한_세션의_기기는_정리_작업이_지운다() throws Exception {
        TestTokens.Login me = login();
        device(me, TOKEN, "IOS");
        jdbc.update("UPDATE login_sessions SET revoked_at = now(), revoke_reason = 'LOGOUT'");

        cleanup.cleanAll();

        assertThat(count("push_devices")).isZero();
    }

    @Autowired
    NotificationCleanupJob cleanup;

    @Test
    void 정리_작업은_90일_지난_알림만_지운다() {
        long user = userId(login());
        long club = fixtures().club("크루", user);
        write(user, NotificationType.CLUB_APPROVED, NotificationTarget.club(club), user, 1);
        jdbc.update("""
                INSERT INTO notifications (user_id, type, target_type, target_id, dedupe_key, created_at)
                VALUES (?, 'CLUB_APPROVED', 'CLUB', ?, 'old', ?)""", user, club,
                Timestamp.from(clock.instant().minus(Duration.ofDays(91))));

        assertThat(cleanup.cleanAll()).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT dedupe_key FROM notifications", String.class)).doesNotContain("old")
                .hasSize(1);
    }

    // ── 알림 설정 ──

    @Test
    void 알림_설정을_끄고_켜면_내_정보에_보인다() throws Exception {
        TestTokens.Login me = login();
        authed(get("/me"), me).andExpect(jsonPath("$.pushEnabled").value(true));
        authed(put("/me/settings").contentType(MediaType.APPLICATION_JSON).content("{\"pushEnabled\":false}"), me)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pushEnabled").value(false));
        assertThat(jdbc.queryForObject("SELECT push_enabled FROM users WHERE id = ?", Boolean.class, userId(me)))
                .isFalse();
        expectProblem(authed(put("/me/settings").contentType(MediaType.APPLICATION_JSON).content("{}"), me), 400,
                "VALIDATION_FAILED");
    }

    @Test
    void 종류마다_켜고_끄며_고르지_않은_것은_기본값이고_남에게_번지지_않는다() throws Exception {
        TestTokens.Login me = login();
        TestTokens.Login other = login();
        authed(get("/me/notification-settings"), me).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].category").value(Matchers.contains("EVENT_NEWS", "CLUB_NOTICE",
                        "RESERVATION", "COMMENT", "SCRAP_DEADLINE")))
                .andExpect(jsonPath("$.items[*].enabled").value(Matchers.contains(true, true, true, true, false)));

        choose(me, "COMMENT", false).andExpect(status().isOk()).andExpect(jsonPath("$.items[3].enabled").value(false))
                .andExpect(jsonPath("$.items[2].enabled").value(true));
        authed(get("/me/notification-settings"), other).andExpect(jsonPath("$.items[3].enabled").value(true));
        choose(me, "COMMENT", true).andExpect(jsonPath("$.items[3].enabled").value(true));
        assertThat(count("notification_choices WHERE agreed_at IS NOT NULL")).isZero();

        // 마감 알림은 켠 시각이 남는다: 꺼도 남고, 켠 것을 또 켜면 그대로, 껐다 켜면 새 시각
        Instant first = clock.instant();
        choose(me, "SCRAP_DEADLINE", true).andExpect(jsonPath("$.items[4].enabled").value(true));
        clock.advance(Duration.ofMinutes(1));
        choose(me, "SCRAP_DEADLINE", true);
        choose(me, "SCRAP_DEADLINE", false);
        assertThat(agreedAt()).isEqualTo(first);
        choose(me, "SCRAP_DEADLINE", true);
        assertThat(agreedAt()).isEqualTo(first.plusSeconds(60));

        expectProblem(choose(me, "NOPE", true), 400, "MALFORMED_REQUEST");
        expectProblem(authed(put("/me/notification-settings/COMMENT").contentType(MediaType.APPLICATION_JSON)
                .content("{}"), me), 400, "VALIDATION_FAILED");
        mockMvc.perform(get("/me/notification-settings")).andExpect(status().isUnauthorized());
    }

    private Instant agreedAt() {
        return jdbc.queryForObject("SELECT agreed_at FROM notification_choices WHERE category = 'SCRAP_DEADLINE'",
                Timestamp.class).toInstant();
    }

    private ResultActions choose(TestTokens.Login login, String category, boolean enabled) throws Exception {
        return authed(put("/me/notification-settings/" + category).contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":" + enabled + "}"), login);
    }

    @Test
    void 하나만_읽음으로_하면_나머지는_그대로고_남의_알림은_404() throws Exception {
        TestTokens.Login me = login();
        TestTokens.Login other = login();
        long club = fixtures().club("크루", userId(me));
        for (int i = 1; i <= 3; i++) {
            write(userId(me), NotificationType.CLUB_APPROVED, NotificationTarget.club(club), userId(me), i);
        }
        String middle = JsonPath.read(body(authed(get("/me/notifications"), me)), "$.items[1].id");
        for (int i = 0; i < 2; i++) {
            authed(post("/me/notifications/" + middle + "/read"), me).andExpect(status().isNoContent());
        }
        authed(get("/me/notifications"), me).andExpect(jsonPath("$.unreadCount").value(2))
                .andExpect(jsonPath("$.items[*].read").value(Matchers.contains(false, true, false)));
        expectProblem(authed(post("/me/notifications/" + middle + "/read"), other), 404, "NOTIFICATION_NOT_FOUND");
        mockMvc.perform(post("/me/notifications/" + middle + "/read")).andExpect(status().isUnauthorized());
    }

    // ── 도우미 ──

    private void write(long user, NotificationType type, NotificationTarget target, Long subject, int basis) {
        tx.executeWithoutResult(s -> writer.write(List.of(user), type, target, subject, subject,
                Instant.ofEpochSecond(basis)));
    }

    private ResultActions device(TestTokens.Login login, String token, String platform) throws Exception {
        return authed(put("/me/push-device").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\",\"platform\":\"" + platform + "\"}"), login);
    }

    private Fixtures fixtures() {
        return new Fixtures(jdbc, tx);
    }

    private long count(String fromWhere) {
        return jdbc.queryForObject("SELECT count(*) FROM " + fromWhere, Long.class);
    }

    private TestTokens.Login login() {
        return testTokens.login(UserStatus.ACTIVE, ClientType.APP);
    }

    private long userId(TestTokens.Login login) {
        return jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, login.userPublicId());
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    private ResultActions authed(MockHttpServletRequestBuilder request, TestTokens.Login login) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken()));
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
    }
}
