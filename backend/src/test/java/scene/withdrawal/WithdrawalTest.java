package scene.withdrawal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.auth.SocialLoginService;
import scene.auth.apple.AppleLoginException;
import scene.auth.apple.AppleRevocation;
import scene.auth.kakao.KakaoClient;
import scene.auth.kakao.KakaoLoginException;
import scene.common.security.AuthCookies;
import scene.notification.Fixtures;
import scene.support.KakaoProofs;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.LoginProvider;
import scene.user.UserStatus;
import scene.user.WithdrawalPeriod;

/** 회원 탈퇴: 신청 · 다시 로그인해 취소 · 30일 뒤 완료 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class,
        WithdrawalTest.FakeProviders.class})
@TestPropertySource(properties = "scene.web.allowed-origins=https://app.scene.test")
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class WithdrawalTest {

    private static final Duration DAY = Duration.ofDays(1);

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
    WithdrawalCompletionJob job;
    @Autowired
    SocialLoginService socialLogin;
    @Autowired
    FakeKakao kakao;
    @Autowired
    FakeApple apple;

    private Fixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new Fixtures(jdbc, tx);
        kakao.reset();
        apple.reset();
    }

    // ── 신청 ──

    @Test
    void 신청하면_모든_기기에서_로그아웃되고_앞으로의_일이_정리된다() throws Exception {
        Person owner = person("회장");
        Person me = person("나가는이");
        Person fan = person("신청자");
        long club = fixtures.club("크루", owner.id());
        fixtures.join(club, me.id());
        long other = fixtures.club("다른크루", owner.id());
        jdbc.update("INSERT INTO club_memberships (club_id, user_id, status, applied_at, apply_reason) "
                + "VALUES (?, ?, 'PENDING', now(), '이유')", other, me.id());
        long resource = fixtures.resource(club, "연습실");
        long mine = fixtures.reservation(club, resource, me.id(), now().plus(DAY));
        long joined = fixtures.reservation(club, resource, owner.id(), now().plus(DAY.multipliedBy(2)));
        fixtures.participant(club, joined, me.id());
        // 남의 유료 행사에 신청, 내 공개 행사에 남이 신청, 내 검수 중 행사
        long theirs = event(owner.id(), null, "PUBLISHED", now().plus(DAY));
        long application = application(theirs, me.id(), 5000);
        long hosted = event(me.id(), null, "PUBLISHED", now().plus(DAY));
        application(hosted, fan.id(), 0);
        long review = event(me.id(), null, "REVIEW", now().plus(DAY));
        long clubEvent = event(me.id(), club, "PUBLISHED", now().plus(DAY));
        testTokens.again(me.login(), ClientType.WEB);

        authed(get("/me/withdrawal"), me)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownedClubs", hasSize(0)))
                .andExpect(jsonPath("$.events", hasSize(2)))
                .andExpect(jsonPath("$.reservations").value(1))
                .andExpect(jsonPath("$.applications").value(1))
                .andExpect(jsonPath("$.paidApplications").value(1))
                .andExpect(jsonPath("$.apple").value(false))
                .andExpect(jsonPath("$.completesAt").value("2026-12-31T19:50:00Z"));
        request(me, false, null)
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andExpect(jsonPath("$.completesAt").value("2026-12-31T19:50:00Z"))
                .andExpect(jsonPath("$.appleDisconnected").doesNotExist());

        assertThat(stateOf(me)).isEqualTo("WITHDRAWAL_PENDING");
        assertThat(count("SELECT count(*) FROM login_sessions WHERE user_id = ? AND revoke_reason = 'WITHDRAWAL'", me.id()))
                .isEqualTo(2);
        authed(get("/me"), me).andExpect(status().isUnauthorized());
        assertThat(text("SELECT end_reason FROM reservations WHERE id = ?", mine)).isEqualTo("MEMBER_LEFT");
        assertThat(text("SELECT status FROM reservations WHERE id = ?", joined)).isEqualTo("CONFIRMED");
        assertThat(count("SELECT count(*) FROM reservation_participants WHERE user_id = ?", me.id())).isZero();
        assertThat(text("SELECT cancel_reason FROM event_applications WHERE id = ?", application)).isEqualTo("WITHDRAWAL");
        assertThat(count("SELECT applied_count FROM event_ticket_types WHERE event_id = ?", theirs)).isZero();
        assertThat(notified("EVENT_APPLICATION_CANCELED")).containsExactly(owner.id());
        assertThat(text("SELECT status FROM events WHERE id = ?", hosted)).isEqualTo("CANCELED");
        assertThat(notified("EVENT_CANCELED")).containsExactly(fan.id());
        assertThat(count("SELECT count(*) FROM events WHERE id = ? AND deleted_at IS NOT NULL", review)).isEqualTo(1);
        // 동아리 행사 · 동아리 소속은 그대로, 대기 중 가입 신청은 취소
        assertThat(text("SELECT status FROM events WHERE id = ?", clubEvent)).isEqualTo("PUBLISHED");
        assertThat(text("SELECT status FROM club_memberships WHERE club_id = ? AND user_id = ?", club, me.id()))
                .isEqualTo("ACTIVE");
        assertThat(text("SELECT end_reason FROM club_memberships WHERE club_id = ? AND user_id = ?", other, me.id()))
                .isEqualTo("CANCELED");
    }

    @Test
    void 소유자인_동아리가_있으면_409이고_아무것도_바뀌지_않는다() throws Exception {
        Person me = person("소유자");
        fixtures.club("내크루", me.id());

        authed(get("/me/withdrawal"), me).andExpect(jsonPath("$.ownedClubs[0].name").value("내크루"));
        String proof = KakaoProofs.of(jdbc, me.id(), now());
        request(me, false, "kakao", proof).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OWNER_MUST_TRANSFER"));
        assertThat(stateOf(me)).isEqualTo("ACTIVE");
        // 거절돼도 쓴 코드는 되살아나지 않는다
        request(me, false, "kakao", proof).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("REAUTH_REQUIRED"));
        // 애플 연결은 신청이 저장된 뒤에만 끊는다
        connect(me, "APPLE", "apple-owner");
        request(me, false, "apple-owner").andExpect(status().isConflict());
        assertThat(apple.disconnected).isEmpty();
        authed(get("/me"), me).andExpect(status().isOk());
    }

    @Test
    void 탈퇴를_신청한_사람에게는_소유자를_넘길_수_없다() throws Exception {
        Person owner = person("소유자");
        Person me = person("나가는이");
        long club = fixtures.club("크루", owner.id());
        fixtures.join(club, me.id());
        request(me, false, null).andExpect(status().isOk());

        authed(post("/clubs/{club}/owner-transfer", publicId("clubs", club)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"userId\":\"" + me.login().userPublicId() + "\"}"), owner)
                .andExpect(status().is4xxClientError());
        assertThat(count("SELECT owner_user_id FROM clubs WHERE id = ?", club)).isEqualTo(owner.id());
    }

    @Test
    void 애플_회원은_연결을_끊고_결과를_알려_준다() throws Exception {
        Person me = person("사과");
        connect(me, "APPLE", "apple-1");
        authed(get("/me/withdrawal"), me).andExpect(jsonPath("$.apple").value(true));
        request(me, false, "apple-1").andExpect(jsonPath("$.appleDisconnected").value(true));
        // 코드는 한 번만 바꾸고, 그때 받은 토큰으로 끊는다
        assertThat(apple.confirmed).containsExactly("apple-1");
        assertThat(apple.disconnected).containsExactly("refresh-apple-1");

        // 실패해도 신청은 된다
        Person failing = person("사과둘");
        connect(failing, "APPLE", "apple-2");
        apple.works = false;
        request(failing, false, "apple-2").andExpect(status().isOk()).andExpect(jsonPath("$.appleDisconnected").value(false));
        assertThat(stateOf(failing)).isEqualTo("WITHDRAWAL_PENDING");
    }

    // ── 본인 확인 ──

    @Test
    void 방금_확인한_증거가_없거나_다른_계정이면_신청되지_않는다() throws Exception {
        Person me = person("나나");
        Person other = person("남남");
        connect(me, "KAKAO", "k-me");
        connect(me, "APPLE", "a-me");
        connect(other, "KAKAO", "k-other");

        // 빌드 7의 카카오 회원: 증거 없이 온다
        refused(authed(post("/me/withdrawal").contentType(MediaType.APPLICATION_JSON).content("{\"deletePosts\":true}"), me),
                me, 403, "REAUTH_REQUIRED");
        refused(request(me, true, "kakao", KakaoProofs.of(jdbc, other.id(), now())), me, 403, "REAUTH_MISMATCH");
        // 같은 번호라도 제공자가 다르면 다른 계정이다
        refused(request(me, true, "kakao", KakaoProofs.code(jdbc, "WITHDRAWAL", "a-me", now())), me, 403, "REAUTH_MISMATCH");
        refused(request(me, true, "a-other"), me, 403, "REAUTH_MISMATCH");
        // 앱이 보낸 ID 토큰은 보지 않는다
        refused(authed(post("/me/withdrawal").contentType(MediaType.APPLICATION_JSON)
                .content("{\"deletePosts\":true,\"identityToken\":\"a-me\"}"), me), me, 403, "REAUTH_REQUIRED");
        refused(request(me, true, "bad"), me, 403, "REAUTH_REQUIRED");
        refused(request(me, true, "down"), me, 503, "SERVICE_UNAVAILABLE");
        assertThat(apple.disconnected).isEmpty();
    }

    @Test
    void 로그인_코드로는_탈퇴할_수_없고_한_번_내민_코드와_늦은_코드는_못_쓴다() throws Exception {
        Person me = person("나나");
        connect(me, "KAKAO", "k-me");
        String loginCode = KakaoProofs.code(jdbc, "LOGIN", "k-me", now());
        refused(request(me, true, "kakao", loginCode), me, 403, "REAUTH_REQUIRED");
        // 용도가 틀려도 코드는 지워졌다
        mockMvc.perform(post("/auth/app/exchange").contentType(MediaType.APPLICATION_JSON).content(loginCode))
                .andExpect(status().isUnauthorized());

        String wrongVerifier = KakaoProofs.of(jdbc, me.id(), now());
        refused(request(me, true, "kakao", wrongVerifier.replace("vvv", "www")), me, 403, "REAUTH_REQUIRED");
        refused(request(me, true, "kakao", wrongVerifier), me, 403, "REAUTH_REQUIRED");

        String late = KakaoProofs.of(jdbc, me.id(), now());
        clock.advance(Duration.ofMinutes(1));
        refused(request(me, true, "kakao", late), me, 403, "REAUTH_REQUIRED");
        request(me, true, null).andExpect(status().isOk());
    }

    private void refused(ResultActions result, Person p, int status, String code) throws Exception {
        result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
        assertThat(stateOf(p)).isEqualTo("ACTIVE");
    }

    @Test
    void 웹은_쿠키를_지운다() throws Exception {
        Person me = person("웹회원");
        TestTokens.Login web = testTokens.again(me.login(), ClientType.WEB);
        List<String> cookies = mockMvc.perform(post("/me/withdrawal").cookie(new Cookie(AuthCookies.ACCESS, web.accessToken()))
                        .header(HttpHeaders.ORIGIN, "https://app.scene.test")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"deletePosts\":false,\"kakao\":"
                                + KakaoProofs.of(jdbc, me.id(), now()) + "}"))
                .andExpect(status().isOk()).andReturn().getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(cookies).hasSize(3).allMatch(c -> c.contains("Max-Age=0"));
    }

    @Test
    void 끝나는_날은_30일이_지난_뒤_처음_도는_새벽_작업이다() {
        // 서울 04:49 신청 → 30일 뒤 04:50, 04:51 신청 → 31일째 04:50
        assertThat(WithdrawalPeriod.completesAt(Instant.parse("2026-12-01T19:49:00Z")))
                .isEqualTo(Instant.parse("2026-12-31T19:50:00Z"));
        assertThat(WithdrawalPeriod.completesAt(Instant.parse("2026-12-01T19:51:00Z")))
                .isEqualTo(Instant.parse("2027-01-01T19:50:00Z"));
    }

    // ── 취소 ──

    @Test
    void 고르는_화면이_없는_옛_앱은_다시_로그인하면_취소되고_새_신청은_30일을_새로_센다() throws Exception {
        Person me = person("돌아온이");
        connect(me, "KAKAO", "77");
        request(me, true, null).andExpect(status().isOk());
        clock.advance(DAY.multipliedBy(29));

        assertThat(login("77")).isInstanceOfSatisfying(SocialLoginService.Outcome.LoggedIn.class,
                in -> assertThat(in.withdrawalCanceled()).isTrue());
        assertThat(stateOf(me)).isEqualTo("ACTIVE");
        assertThat(count("SELECT count(*) FROM users WHERE withdrawal_requested_at IS NULL AND NOT delete_posts_on_withdrawal AND id = ?",
                me.id())).isEqualTo(1);
        // 두 번째 로그인은 평소처럼
        assertThat(login("77")).isInstanceOfSatisfying(SocialLoginService.Outcome.LoggedIn.class,
                in -> assertThat(in.withdrawalCanceled()).isFalse());

        clock.advance(DAY.multipliedBy(5));
        assertThat(job.completeAll()).isZero();
        assertThat(kakao.unlinked).isEmpty();
    }

    @Test
    void 새_앱은_로그인해도_대기이고_직접_취소해야_돌아온다() throws Exception {
        Person me = person("돌아온이");
        connect(me, "KAKAO", "78");
        request(me, true, null).andExpect(status().isOk());
        clock.advance(DAY.multipliedBy(29));

        TestTokens.Login again = pendingLogin(me, "78");
        authed(get("/me"), again).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WITHDRAWAL_PENDING"))
                .andExpect(jsonPath("$.withdrawalCompletesAt").value("2026-12-31T19:50:00Z"));
        // 대기 세션에는 내 정보 보기와 취소 말고 열지 않는다
        for (String path : List.of("/me/withdrawal", "/me/clubs", "/me/notifications", "/me/scraps", "/me/applications",
                "/me/notification-settings", "/me/blocks")) {
            authed(get(path), again).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("WITHDRAWAL_PENDING"));
        }

        authed(delete("/me/withdrawal"), again).andExpect(status().isNoContent());
        authed(get("/me"), again).andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.withdrawalCompletesAt").doesNotExist());
        // 두 번 눌러도 된다
        authed(delete("/me/withdrawal"), again).andExpect(status().isNoContent());
        assertThat(count("SELECT count(*) FROM users WHERE withdrawal_requested_at IS NULL AND NOT delete_posts_on_withdrawal AND id = ?",
                me.id())).isEqualTo(1);
        clock.advance(DAY.multipliedBy(5));
        assertThat(job.completeAll()).isZero();
    }

    @Test
    void 정지_중에_탈퇴한_회원은_취소하면_정지로_돌아온다() throws Exception {
        Person me = person("정지된이");
        connect(me, "KAKAO", "79");
        request(me, false, null).andExpect(status().isOk());
        jdbc.update("INSERT INTO user_suspensions (user_id, reason, starts_at, suspended_by_user_id) VALUES (?, 'ABUSE', now(), ?)",
                me.id(), me.id());

        TestTokens.Login again = pendingLogin(me, "79");
        authed(delete("/me/withdrawal"), again).andExpect(status().isNoContent());
        authed(get("/me"), again).andExpect(jsonPath("$.status").value("SUSPENDED"));
        authed(delete("/me/withdrawal"), again).andExpect(status().isNoContent());
        assertThat(stateOf(me)).isEqualTo("SUSPENDED");
        authed(get("/me/clubs"), again).andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"));
    }

    @Test
    void 삼십일이_지났어도_지우기_전이면_취소되고_지운_뒤면_401() throws Exception {
        Person late = person("늦은이");
        connect(late, "KAKAO", "80");
        request(late, false, null).andExpect(status().isOk());
        clock.advance(DAY.multipliedBy(30));
        TestTokens.Login again = pendingLogin(late, "80");
        authed(delete("/me/withdrawal"), again).andExpect(status().isNoContent());
        assertThat(job.completeAll()).isZero();

        Person gone = person("지워진이");
        connect(gone, "KAKAO", "81");
        request(gone, false, null).andExpect(status().isOk());
        clock.advance(DAY.multipliedBy(30));
        TestTokens.Login pending = pendingLogin(gone, "81");
        assertThat(job.completeAll()).isEqualTo(1);
        authed(delete("/me/withdrawal"), pending).andExpect(status().isUnauthorized());
        assertThat(stateOf(gone)).isEqualTo("WITHDRAWN");
    }

    /** 새 앱의 로그인: 취소되지 않고 대기 세션이 생긴다 */
    private TestTokens.Login pendingLogin(Person p, String kakaoUserId) {
        assertThat(socialLogin.login(LoginProvider.KAKAO, kakaoUserId, ClientType.APP, true))
                .isInstanceOfSatisfying(SocialLoginService.Outcome.LoggedIn.class,
                        in -> assertThat(in.withdrawalCanceled()).isFalse());
        assertThat(stateOf(p)).isEqualTo("WITHDRAWAL_PENDING");
        return testTokens.again(p.login(), ClientType.APP);
    }

    // ── 완료 ──

    @Test
    void 삼십일이_되기_전에는_지우지_않고_두_번_돌려도_같다() throws Exception {
        Person me = person("나가는이");
        connect(me, "KAKAO", "88");
        request(me, false, null).andExpect(status().isOk());

        clock.advance(DAY.multipliedBy(30).minusSeconds(1));
        assertThat(job.completeAll()).isZero();
        clock.advance(Duration.ofSeconds(1));
        assertThat(job.completeAll()).isEqualTo(1);
        assertThat(job.completeAll()).isZero();
        assertThat(stateOf(me)).isEqualTo("WITHDRAWN");
        assertThat(kakao.unlinked).containsExactly("88");
        // 같은 소셜 계정은 처음 온 사람, 닉네임은 다시 쓸 수 있다
        assertThat(login("88")).isInstanceOf(SocialLoginService.Outcome.Signup.class);
        jdbc.update("INSERT INTO users (status, nickname) VALUES ('ACTIVE', ?)", me.nickname());
    }

    @Test
    void 글을_남기면_이름만_사라지고_글은_작성자_없이_남는다() throws Exception {
        Person owner = person("회장");
        Person me = person("나가는이");
        long club = fixtures.club("크루", owner.id());
        Seed mine = seed(me, club);
        request(me, false, null).andExpect(status().isOk());

        // 신청하자마자 동아리 글에서 이름이 가려진다
        String posts = "/clubs/" + publicId("clubs", club) + "/posts";
        authed(get(posts), owner).andExpect(jsonPath("$.items[0].author.left").value(true))
                .andExpect(jsonPath("$.items[0].author.nickname").doesNotExist());
        complete();

        assertNoTrace(mine.personal());
        assertThat(allText()).contains(mine.post(), mine.comment(), mine.eventComment());
        assertThat(count("SELECT count(*) FROM club_memberships WHERE user_id = ? AND board_seen_post_id IS NOT NULL", me.id()))
                .isZero();
        assertThat(count("SELECT count(*) FROM club_roles WHERE member_user_id = ?", me.id())).isZero();
        assertThat(count("SELECT count(*) FROM club_role_history WHERE member_user_id = ?", me.id())).isZero();
        assertThat(count("SELECT count(*) FROM club_role_history WHERE name_after = '담당'")).isEqualTo(1);
        TestTokens.Login fresh = testTokens.again(owner.login(), ClientType.APP);
        authed(get(posts), fresh).andExpect(jsonPath("$.items[0].author.left").value(true))
                .andExpect(jsonPath("$.items[0].title").value(mine.post()));
        for (String path : List.of("/history/members", "/members")) {
            String body = authed(get("/clubs/" + publicId("clubs", club) + path), fresh).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(body).doesNotContain(me.nickname(), mine.clubNickname());
        }
    }

    @Test
    void 모두_지우기를_고르면_글도_사라지고_남의_자료는_한_줄도_바뀌지_않는다() throws Exception {
        Person owner = person("회장");
        Person me = person("나가는이");
        Person other = person("남는이");
        long club = fixtures.club("크루", owner.id());
        Seed mine = seed(me, club);
        Seed theirs = seed(other, club);
        connect(other, "KAKAO", "99");
        long cover = photo(me.id(), null, "CLUB_COVER");
        jdbc.update("UPDATE clubs SET cover_photo_id = ? WHERE id = ?", cover, club);
        long clubEvent = event(me.id(), club, "PUBLISHED", now().minus(DAY.multipliedBy(3)));
        long clubPoster = photo(me.id(), null, "EVENT");
        jdbc.update("INSERT INTO event_photos (event_id, photo_id, position) VALUES (?, ?, 0)", clubEvent, clubPoster);
        // 내 글에 남이 단 댓글
        long reply = comment(club, mine.postId(), other.id(), "남이 단 댓글");
        Map<String, List<String>> before = rowsOf(other.id());
        request(me, true, null).andExpect(status().isOk());

        complete();

        assertNoTrace(mine.personal());
        assertNoTrace(List.of(mine.post(), mine.comment(), mine.eventComment()));
        assertNoTrace(mine.event());
        assertThat(allText()).contains(theirs.personal()).contains(theirs.post(), theirs.comment(), theirs.eventComment())
                .contains(theirs.event());
        assertThat(rowsOf(other.id())).isEqualTo(before);
        assertThat(text("SELECT body FROM post_comments WHERE id = ?", reply)).isEqualTo("남이 단 댓글");
        // 내 사진은 모두 지운 사진, 동아리 대표 사진 · 동아리 행사 포스터는 그대로
        assertThat(jdbc.queryForList("SELECT id FROM photos WHERE owner_user_id = ? AND status = 'IN_USE'", Long.class, me.id()))
                .containsExactlyInAnyOrder(cover, clubPoster);
        assertThat(text("SELECT status FROM events WHERE id = ?", clubEvent)).isEqualTo("PUBLISHED");
        assertThat(count("SELECT count(*) FROM events WHERE id = ? AND deleted_at IS NULL", clubEvent)).isEqualTo(1);
    }

    @Test
    void 한_명이_실패해도_다음_사람은_끝나고_실패로_남는다() throws Exception {
        Person stuck = person("소유자");
        Person me = person("나가는이");
        request(stuck, false, null).andExpect(status().isOk());
        request(me, false, null).andExpect(status().isOk());
        // 신청 뒤 어떤 경로로든 소유자가 됐다
        long club = fixtures.club("남은크루", stuck.id());
        // 넘겨받을 활동 회원이 없다: 남은 부원이 정지 중
        Person paused = person("정지부원");
        fixtures.join(club, paused.id());
        jdbc.update("UPDATE users SET status = 'SUSPENDED' WHERE id = ?", paused.id());
        clock.advance(DAY.multipliedBy(30));
        // 바로 앞 시험이 남긴 1분 잠금 (ShedLock)
        jdbc.update("UPDATE shedlock SET lock_until = locked_at");

        job.run();

        assertThat(stateOf(stuck)).isEqualTo("WITHDRAWAL_PENDING");
        assertThat(stateOf(me)).isEqualTo("WITHDRAWN");
        assertThat(text("SELECT result FROM batch_runs WHERE job = 'withdrawal-completion'")).isEqualTo("FAILED");
    }

    @Test
    void 카카오가_안_되면_사흘_동안_다시_하고_그_뒤에는_끊기_없이_끝낸다() throws Exception {
        Person me = person("카카오");
        connect(me, "KAKAO", "55");
        request(me, false, null).andExpect(status().isOk());
        kakao.works = false;
        clock.advance(DAY.multipliedBy(30));
        for (int day = 0; day < 3; day++) {
            assertThatThrownBy(job::completeAll).hasMessageContaining("실패 1명");
            assertThat(stateOf(me)).isEqualTo("WITHDRAWAL_PENDING");
            assertThat(text("SELECT nickname FROM users WHERE id = ?", me.id())).isEqualTo(me.nickname());
            clock.advance(DAY);
        }
        assertThat(job.completeAll()).isEqualTo(1);
        assertThat(stateOf(me)).isEqualTo("WITHDRAWN");
    }

    @Test
    void 완료하는_사이_로그인하면_기다렸다가_처음_온_사람이_된다() throws Exception {
        Person me = person("겹침");
        connect(me, "KAKAO", "66");
        request(me, false, null).andExpect(status().isOk());
        clock.advance(DAY.multipliedBy(30));
        kakao.hold = new CountDownLatch(1);

        CompletableFuture<Integer> completing = CompletableFuture.supplyAsync(job::completeAll);
        assertThat(kakao.entered.await(10, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<SocialLoginService.Outcome> login = CompletableFuture.supplyAsync(() -> login("66"));
        Thread.sleep(300);
        assertThat(login).isNotDone();
        kakao.hold.countDown();

        assertThat(completing.get(10, TimeUnit.SECONDS)).isEqualTo(1);
        assertThat(login.get(10, TimeUnit.SECONDS)).isInstanceOf(SocialLoginService.Outcome.Signup.class);
        assertThat(count("SELECT count(*) FROM login_sessions WHERE user_id = ?", me.id())).isZero();
    }

    @Test
    void 운영자가_대신_넣은_신청도_완료_때_예약까지_정리된다() {
        Person owner = person("회장");
        Person me = person("메일요청");
        long club = fixtures.club("크루", owner.id());
        fixtures.join(club, me.id());
        long resource = fixtures.resource(club, "연습실");
        long future = fixtures.reservation(club, resource, me.id(), now().plus(DAY.multipliedBy(40)));
        jdbc.update("UPDATE users SET status = 'WITHDRAWAL_PENDING', withdrawal_requested_at = ? WHERE id = ?",
                Timestamp.from(now()), me.id());

        complete();

        assertThat(text("SELECT status FROM reservations WHERE id = ?", future)).isEqualTo("CANCELED");
        assertThat(count("SELECT count(*) FROM login_sessions WHERE user_id = ?", me.id())).isZero();
    }

    // ── 자료 ──

    private record Person(TestTokens.Login login, long id, String nickname) {
    }

    /** 이 사람이 남긴 글자들. personal은 탈퇴하면 어디에도 없어야 한다 */
    private record Seed(List<String> personal, String clubNickname, long postId, String post, String comment,
            String eventComment, List<String> event) {
    }

    private Person person(String nickname) {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        jdbc.update("UPDATE users SET nickname = ? WHERE public_id = ?", nickname, login.userPublicId());
        return new Person(login, jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class,
                login.userPublicId()), nickname);
    }

    /** 지난 활동 한 벌: 모든 기능에 이 사람만의 글자를 남긴다 */
    private Seed seed(Person p, long club) {
        String k = "<" + p.id() + ">";
        long id = p.id();
        long clubPhoto = photo(id, club, "MEMBER_PROFILE");
        jdbc.update("UPDATE users SET real_name = ?, bio = ?, profile_photo_id = ? WHERE id = ?", "실명" + k, "소개" + k,
                photo(id, null, "USER_PROFILE"), id);
        jdbc.update("INSERT INTO terms_agreements (user_id, type, version, agreed_at) VALUES (?, 'AGE_14', '1', now())", id);
        jdbc.update("INSERT INTO service_admins (user_id) VALUES (?)", id);
        fixtures.join(club, id);
        jdbc.update("UPDATE club_memberships SET nickname = ?, bio = ?, profile_photo_id = ? WHERE club_id = ? AND user_id = ?",
                "동닉" + k, "동소개" + k, clubPhoto, club, id);
        jdbc.update("INSERT INTO membership_history (club_id, user_id, action, actor_user_id, reason) VALUES (?, ?, 'REJECTED', ?, ?)",
                club, id, id, "거절이유" + k);
        jdbc.update("""
                INSERT INTO admin_actions (action, admin_user_id, subject_user_id, club_id, previous_user_id, reason, created_at)
                VALUES ('OWNER_RECOVERED', ?, ?, ?, ?, ?, now())""", id, id, club, id, "복구이유" + k);
        // 매니저: 이 사람만 쓰는 역할과 그 기록
        long manager = jdbc.queryForObject("INSERT INTO club_roles (club_id, name, member_user_id) VALUES (?, '담당', ?) RETURNING id",
                Long.class, club, id);
        jdbc.update("INSERT INTO club_role_permissions (role_id, permission) VALUES (?, 'ITEM_MANAGE')", manager);
        jdbc.update("UPDATE club_memberships SET role_id = ? WHERE club_id = ? AND user_id = ?", manager, club, id);
        jdbc.update("""
                INSERT INTO club_role_history (club_id, role_public_id, action, actor_user_id, name_after, member_user_id)
                SELECT club_id, public_id, 'CREATED', (SELECT owner_user_id FROM clubs WHERE id = club_id), name, member_user_id
                FROM club_roles WHERE id = ?""", manager);
        // 게시판: 글 · 사진 · 댓글 · 좋아요 + 예전에 지운 글
        long post = writePost(club, id, "글" + k, false);
        jdbc.update("INSERT INTO post_photos (club_id, post_id, photo_id, position) VALUES (?, ?, ?, 0)", club, post,
                photo(id, club, "CLUB_POST"));
        writePost(club, id, "지운글" + k, true);
        long comment = comment(club, post, id, "댓글" + k);
        jdbc.update("INSERT INTO post_likes (club_id, post_id, user_id) VALUES (?, ?, ?)", club, post, id);
        jdbc.update("INSERT INTO post_comment_likes (club_id, comment_id, user_id) VALUES (?, ?, ?)", club, comment, id);
        // 지난 예약 + 사용 후 기록
        long resource = fixtures.resource(club, "연습실" + id);
        long reservation = fixtures.reservation(club, resource, id, now().minus(DAY));
        jdbc.update("UPDATE reservations SET memo = ? WHERE id = ?", "메모" + k, reservation);
        jdbc.update("INSERT INTO reservation_returns (club_id, reservation_id, message) VALUES (?, ?, ?)", club, reservation,
                "반납" + k);
        jdbc.update("INSERT INTO reservation_return_photos (club_id, reservation_id, photo_id, position) VALUES (?, ?, ?, 0)",
                club, reservation, photo(id, club, "CLUB_ITEM"));
        // 전달한 거절 사유, 앞으로의 정기 예약에 함께 쓰는 사람, 게시판에서 마지막으로 본 글
        long rejected = fixtures.reservation(club, resource, id, now().minus(DAY.multipliedBy(3)));
        jdbc.update("UPDATE reservations SET status = 'REJECTED', end_reason = 'REJECTED_BY_APPROVER', reject_reason = ?, "
                + "reject_reason_shared = true WHERE id = ?", "예약거절" + k, rejected);
        jdbc.update("UPDATE club_memberships SET board_seen_post_id = ? WHERE club_id = ? AND user_id = ?", post, club, id);
        // 지난 개인 행사 + 계좌, 그 행사에 낸 신청 · 댓글 · 좋아요
        long event = event(id, null, "PUBLISHED", now().minus(DAY.multipliedBy(2)));
        jdbc.update("UPDATE events SET title = ?, address = ?, description = ?, instagram_url = ? WHERE id = ?", "행사" + k,
                "행사주소" + k, "행사설명" + k, "https://instagram.com/행사인스타" + k, event);
        jdbc.update("""
                INSERT INTO event_revisions (event_id, kind, status, submitted_by_user_id, starts_at, ends_at, region, place_name,
                                             address, apply_method, onsite_also, external_url)
                SELECT id, 'CHANGE', 'WITHDRAWN', ?, starts_at, ends_at, region, '장소', ?, 'EXTERNAL', false, ?
                FROM events WHERE id = ?""", id, "수정주소" + k, "https://form.test/수정링크" + k, event);
        jdbc.update("INSERT INTO event_photos (event_id, photo_id, position) VALUES (?, ?, 0)", event, photo(id, null, "EVENT"));
        jdbc.update("INSERT INTO event_application_forms (event_id, bank_name, account_number, account_holder) VALUES (?, '은행', ?, ?)",
                event, "계좌" + k, "예금주" + k);
        long application = application(event, id, 1000);
        jdbc.update("UPDATE event_applications SET contact = ?, affiliation = ?, depositor_name = ?, answers = CAST(? AS jsonb) WHERE id = ?",
                "연락처" + k, "소속" + k, "입금자" + k, "{\"q\":\"답" + k + "\"}", application);
        long eventComment = jdbc.queryForObject("INSERT INTO event_comments (event_id, author_user_id, body) VALUES (?, ?, ?) RETURNING id",
                Long.class, event, id, "행사댓글" + k);
        jdbc.update("INSERT INTO event_likes (event_id, user_id) VALUES (?, ?)", event, id);
        jdbc.update("INSERT INTO event_scraps (event_id, user_id) VALUES (?, ?)", event, id);
        jdbc.update("INSERT INTO event_applied_marks (event_id, user_id) VALUES (?, ?)", event, id);
        jdbc.update("INSERT INTO event_comment_likes (comment_id, user_id) VALUES (?, ?)", eventComment, id);
        jdbc.update("INSERT INTO notifications (user_id, type, target_type, target_id, dedupe_key) VALUES (?, 'CLUB_APPROVED', 'CLUB', ?, ?)",
                id, club, "seed" + id);
        List<String> personal = new ArrayList<>(List.of(p.nickname()));
        for (String word : List.of("실명", "소개", "동닉", "동소개", "거절이유", "복구이유", "지운글", "메모", "반납", "예약거절", "계좌", "예금주", "연락처",
                "소속", "입금자", "답")) {
            personal.add(word + k);
        }
        return new Seed(personal, "동닉" + k, post, "글" + k, "댓글" + k, "행사댓글" + k,
                List.of("행사" + k, "행사주소" + k, "행사설명" + k, "행사인스타" + k, "수정주소" + k, "수정링크" + k));
    }

    private long photo(long owner, Long club, String purpose) {
        return jdbc.queryForObject("""
                INSERT INTO photos (owner_user_id, club_id, purpose, visibility, status, width, height, used_at)
                VALUES (?, ?, ?, ?, 'IN_USE', 10, 10, now()) RETURNING id""", Long.class, owner, club, purpose,
                club == null ? "PUBLIC" : "CLUB");
    }

    private long writePost(long club, long author, String text, boolean deleted) {
        return jdbc.queryForObject("""
                INSERT INTO posts (club_id, author_user_id, kind, title, body, deleted_at, deleted_by_user_id)
                VALUES (?, ?, 'POST', ?, ?, ?, ?) RETURNING id""", Long.class, club, author, text, text,
                deleted ? Timestamp.from(now()) : null, deleted ? author : null);
    }

    private long comment(long club, long post, long author, String text) {
        return jdbc.queryForObject("INSERT INTO post_comments (club_id, post_id, author_user_id, body) VALUES (?, ?, ?, ?) RETURNING id",
                Long.class, club, post, author, text);
    }

    private long event(long creator, Long club, String status, Instant startsAt) {
        return jdbc.queryForObject("""
                INSERT INTO events (created_by_user_id, host_club_id, status, kind, title, starts_at, ends_at, region,
                                    place_name, address, paid, apply_method, published_at)
                VALUES (?, ?, ?, 'JAM', '행사', ?, ?, 'SEOUL', '장소', '주소', true, 'IN_APP', ?) RETURNING id""", Long.class,
                creator, club, status, Timestamp.from(startsAt), Timestamp.from(startsAt.plus(Duration.ofHours(2))),
                status.equals("PUBLISHED") ? Timestamp.from(now()) : null);
    }

    private long application(long event, long user, int price) {
        long ticket = jdbc.queryForObject("""
                INSERT INTO event_ticket_types (event_id, position, name, price, applied_count) VALUES (?, 0, '일반', ?, 1)
                RETURNING id""", Long.class, event, price);
        return jdbc.queryForObject("""
                INSERT INTO event_applications (event_id, ticket_type_id, user_id, price, consent_version, applied_at)
                VALUES (?, ?, ?, ?, '1', now()) RETURNING id""", Long.class, event, ticket, user, price);
    }

    private void connect(Person p, String provider, String providerUserId) {
        jdbc.update("INSERT INTO login_methods (user_id, provider, provider_user_id) VALUES (?, ?, ?)", p.id(), provider,
                providerUserId);
    }

    // ── 확인 ──

    /** 모든 표의 모든 행을 글자로 */
    private String allText() {
        StringBuilder all = new StringBuilder();
        for (String table : tables()) {
            jdbc.queryForList("SELECT t::text FROM \"" + table + "\" t", String.class).forEach(r -> all.append(r).append('\n'));
        }
        return all.toString();
    }

    private void assertNoTrace(List<String> words) {
        assertThat(allText()).doesNotContain(words);
    }

    private List<String> tables() {
        return jdbc.queryForList("SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename NOT IN "
                + "('schools', 'flyway_schema_history')", String.class);
    }

    /** 이 회원을 가리키는 모든 외래 키 열 + 회원 행. 새 표가 생겨도 저절로 들어온다 */
    private Map<String, List<String>> rowsOf(long user) {
        Set<String> columns = new HashSet<>(jdbc.queryForList("""
                SELECT table_name || '.' || column_name FROM information_schema.columns
                WHERE table_schema = 'public' AND data_type = 'bigint' AND (column_name = 'user_id' OR column_name LIKE '%\\_user\\_id')
                """, String.class));
        Map<String, List<String>> rows = new LinkedHashMap<>();
        rows.put("users", jdbc.queryForList("SELECT t::text FROM users t WHERE id = ?", String.class, user));
        for (String column : new TreeSet<>(columns)) {
            String[] c = column.split("\\.");
            rows.put(column, jdbc.queryForList("SELECT t::text FROM \"" + c[0] + "\" t WHERE \"" + c[1] + "\" = ? ORDER BY 1",
                    String.class, user));
        }
        assertThat(rows).hasSizeGreaterThan(20);
        return rows;
    }

    private void complete() {
        clock.advance(DAY.multipliedBy(30));
        assertThat(job.completeAll()).isEqualTo(1);
    }

    private SocialLoginService.Outcome login(String kakaoUserId) {
        return socialLogin.login(LoginProvider.KAKAO, kakaoUserId, ClientType.APP, false);
    }

    private ResultActions request(Person p, boolean deletePosts, String code) throws Exception {
        return code == null ? request(p, deletePosts, "kakao", KakaoProofs.of(jdbc, p.id(), now()))
                : request(p, deletePosts, "appleAuthorizationCode", "\"" + code + "\"");
    }

    private ResultActions request(Person p, boolean deletePosts, String proof, String value) throws Exception {
        return authed(post("/me/withdrawal").contentType(MediaType.APPLICATION_JSON)
                .content("{\"deletePosts\":" + deletePosts + ",\"" + proof + "\":" + value + "}"), p);
    }

    private ResultActions authed(MockHttpServletRequestBuilder request, Person p)
            throws Exception {
        return authed(request, p.login());
    }

    private ResultActions authed(MockHttpServletRequestBuilder request,
            TestTokens.Login login) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken()));
    }

    private Instant now() {
        return clock.instant();
    }

    private String stateOf(Person p) {
        return text("SELECT status FROM users WHERE id = ?", p.id());
    }

    private String text(String sql, Object... args) {
        return jdbc.queryForObject(sql, String.class, args);
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private UUID publicId(String table, long id) {
        return jdbc.queryForObject("SELECT public_id FROM " + table + " WHERE id = ?", UUID.class, id);
    }

    private List<Long> notified(String type) {
        return jdbc.queryForList("SELECT user_id FROM notifications WHERE type = ?", Long.class, type);
    }

    // ── 가짜 카카오 · 애플 ──

    static class FakeKakao implements KakaoClient {

        final List<String> unlinked = new ArrayList<>();
        volatile boolean works;
        volatile CountDownLatch hold;
        volatile CountDownLatch entered;

        void reset() {
            unlinked.clear();
            works = true;
            hold = null;
            entered = new CountDownLatch(1);
        }

        @Override
        public String authorizeUrl(String state, String codeChallenge, boolean reauthenticate) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String fetchUserId(String code, String codeVerifier) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void unlink(String kakaoUserId) {
            entered.countDown();
            if (hold != null) {
                try {
                    assertThat(hold.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
            if (!works) {
                throw new KakaoLoginException("가짜 카카오 장애");
            }
            unlinked.add(kakaoUserId);
        }
    }

    /** 인가 코드 = 확인한 애플 사용자 ID. "bad"는 이미 쓴 코드, "down"은 애플 장애 */
    static class FakeApple implements AppleRevocation {

        final List<String> confirmed = new ArrayList<>();
        final List<String> disconnected = new ArrayList<>();
        volatile boolean works;

        void reset() {
            confirmed.clear();
            disconnected.clear();
            works = true;
        }

        @Override
        public Confirmed confirm(String authorizationCode) {
            confirmed.add(authorizationCode);
            switch (authorizationCode) {
                case "bad" -> throw AppleLoginException.rejected("쓴 코드", null);
                case "down" -> throw AppleLoginException.unavailable("장애", null);
                default -> {
                    return new Confirmed(authorizationCode, "refresh-" + authorizationCode);
                }
            }
        }

        @Override
        public boolean disconnect(Confirmed confirmed) {
            disconnected.add(confirmed.refreshToken());
            return works;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeProviders {

        @Bean
        @Primary
        FakeKakao fakeKakao() {
            return new FakeKakao();
        }

        @Bean
        @Primary
        FakeApple fakeApple() {
            return new FakeApple();
        }
    }
}
