package scene.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import scene.TestcontainersConfiguration;
import scene.auth.kakao.KakaoClient;
import scene.auth.kakao.KakaoLoginException;
import scene.common.security.AuthCookies;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestUsers;
import scene.support.TruncateTables;
import scene.user.LoginProvider;
import scene.user.UserStatus;

/**
 * 카카오 로그인 흐름. 카카오는 가짜({@link FakeKakao}: 인가 코드 = 카카오 회원번호, "fail"로 시작하면 카카오 오류).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class, KakaoLoginApiTest.FakeKakaoConfig.class})
@TestPropertySource(properties = {
        "scene.kakao.client-id=test-client",
        "scene.kakao.client-secret=test-secret",
        "scene.kakao.redirect-uri=http://localhost/auth/kakao/callback",
        "scene.auth.web-url=" + KakaoLoginApiTest.WEB,
        "scene.web.allowed-origins=" + KakaoLoginApiTest.WEB})
@TruncateTables
@ExtendWith(MutableClock.Reset.class)
class KakaoLoginApiTest {

    static final String WEB = "https://app.scene.test";
    private static final String VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    private static final String CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    MutableClock clock;

    @Autowired
    FakeKakao kakao;

    @Autowired
    SignupTokens signupTokens;

    // ── 시작 ──

    @Test
    void 시작하면_카카오로_보내고_상태_쿠키를_콜백_경로에만_굽는다() throws Exception {
        MvcResult result = mockMvc.perform(get("/auth/kakao/authorize").param("client", "web"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn();

        Map<String, String> query = query(result.getResponse().getHeader(HttpHeaders.LOCATION));
        assertThat(query.get("state")).hasSize(43);
        assertThat(query.get("code_challenge")).hasSize(43);
        assertThat(setCookies(result)).singleElement().asString()
                .startsWith(AuthCookies.OAUTH + "=")
                .contains("Path=/auth/kakao/callback;", "Max-Age=600", "HttpOnly", "Secure", "SameSite=Lax");
    }

    @Test
    void 앱은_S256_challenge가_있어야_시작한다() throws Exception {
        mockMvc.perform(get("/auth/kakao/authorize").param("client", "app")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/auth/kakao/authorize").param("client", "app").param("code_challenge", CHALLENGE)
                .param("code_challenge_method", "plain")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/auth/kakao/authorize").param("client", "app").param("code_challenge", "short"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/auth/kakao/authorize").param("client", "desktop")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/auth/kakao/authorize").param("client", "app").param("code_challenge", CHALLENGE)
                .param("code_challenge_method", "S256")).andExpect(status().isFound());
    }

    // ── 웹 ──

    @Test
    void 가입한_회원은_세션_쿠키를_받고_웹으로_간다() throws Exception {
        UUID user = member("1001", UserStatus.ACTIVE);
        Started started = start("web", null);

        MvcResult result = callback(started, "1001")
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, WEB + "/"))
                .andReturn();

        // 카카오에 보낸 PKCE: 콜백 때 넘긴 verifier가 시작 때 보낸 challenge와 맞는다
        assertThat(Pkce.challenge(kakao.lastVerifier)).isEqualTo(started.kakaoChallenge());
        List<String> cookies = setCookies(result);
        assertThat(cookie(cookies, AuthCookies.OAUTH)).contains("Max-Age=0");
        assertThat(cookie(cookies, AuthCookies.ACCESS)).contains("Path=/;", "HttpOnly");
        assertThat(cookie(cookies, AuthCookies.REFRESH)).contains("Path=/auth;", "HttpOnly");
        assertThat(sessions(user, "WEB")).isEqualTo(1);
    }

    @Test
    void 돌아갈_경로는_우리_웹_안의_경로만() throws Exception {
        member("1002", UserStatus.ACTIVE);
        assertThat(loginWebTo("/clubs/abc?tab=notice")).isEqualTo(WEB + "/clubs/abc?tab=notice");
        for (String unsafe : List.of("//evil.example", "https://evil.example", "/\\evil.example", "evil",
                "/a b", "/x#frag")) {
            assertThat(loginWebTo(unsafe)).as(unsafe).isEqualTo(WEB + "/");
        }
    }

    @Test
    void 탈퇴_대기_회원은_웹과_새_앱에서는_대기로_들어오고_옛_앱에서만_바로_취소된다() throws Exception {
        UUID web = member("711", UserStatus.WITHDRAWAL_PENDING);
        callback(start("web", null), "711").andExpect(header().string(HttpHeaders.LOCATION, WEB + "/"));
        assertThat(state(web)).isEqualTo("WITHDRAWAL_PENDING");
        assertThat(sessions(web, "WEB")).isEqualTo(1);

        UUID app = member("712", UserStatus.WITHDRAWAL_PENDING);
        mockMvc.perform(post("/auth/app/exchange").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + appCode("712") + "\",\"codeVerifier\":\"" + VERIFIER + "\",\"choosesWithdrawal\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.withdrawalCanceled").doesNotExist());
        assertThat(state(app)).isEqualTo("WITHDRAWAL_PENDING");

        exchange(appCode("712"), VERIFIER).andExpect(status().isOk())
                .andExpect(jsonPath("$.withdrawalCanceled").value(true));
        exchange(appCode("712"), VERIFIER).andExpect(status().isOk())
                .andExpect(jsonPath("$.withdrawalCanceled").doesNotExist());
        assertThat(state(app)).isEqualTo("ACTIVE");
    }

    // ── 탈퇴 본인 확인 ──

    @Test
    void 웹의_탈퇴_확인은_세션_없이_5분_쿠키만_주고_그_쿠키로_신청한다() throws Exception {
        UUID user = member("721", UserStatus.ACTIVE);
        MvcResult result = callback(startWithdrawal("web"), "721")
                .andExpect(header().string(HttpHeaders.LOCATION, WEB + "/me/withdraw?confirmed=1")).andReturn();
        assertThat(kakao.reauthenticated).isTrue();
        String proof = cookie(setCookies(result), AuthCookies.WITHDRAWAL);
        assertThat(proof).contains("Path=/me/withdrawal;", "Max-Age=300", "HttpOnly", "Secure", "SameSite=Lax");
        assertThat(cookie(setCookies(result), AuthCookies.ACCESS, false)).isNull();
        assertThat(cookie(setCookies(result), AuthCookies.REFRESH, false)).isNull();
        assertThat(sessions(user, "WEB")).isZero();
        assertThat(state(user)).isEqualTo("ACTIVE");

        String mine = accessCookie("721");
        // 우리 웹이 아닌 곳에서 온 요청, 다른 회원, 고친 쿠키는 안 된다
        withdraw(mine, value(proof), "https://evil.example").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ORIGIN_NOT_ALLOWED"));
        member("722", UserStatus.ACTIVE);
        withdraw(accessCookie("722"), value(proof), WEB).andExpect(jsonPath("$.code").value("REAUTH_MISMATCH"));
        withdraw(mine, value(proof).substring(0, value(proof).length() - 4) + "AAAA", WEB)
                .andExpect(jsonPath("$.code").value("REAUTH_REQUIRED"));
        withdraw(mine, value(proof), WEB).andExpect(status().isOk());
        assertThat(state(user)).isEqualTo("WITHDRAWAL_PENDING");
    }

    @Test
    void 탈퇴_확인_쿠키는_남겨_두어도_5분_뒤에는_통하지_않고_로그아웃하면_지운다() throws Exception {
        member("723", UserStatus.ACTIVE);
        String proof = value(cookie(setCookies(callback(startWithdrawal("web"), "723").andReturn()), AuthCookies.WITHDRAWAL));
        String mine = accessCookie("723");
        clock.advance(WithdrawalProofs.COOKIE_LIFETIME);
        withdraw(mine, proof, WEB).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("REAUTH_REQUIRED"));

        MvcResult logout = mockMvc.perform(post("/auth/logout").cookie(new Cookie(AuthCookies.REFRESH, "x"))
                .header(HttpHeaders.ORIGIN, WEB)).andExpect(status().isNoContent()).andReturn();
        assertThat(cookie(setCookies(logout), AuthCookies.WITHDRAWAL)).contains("Path=/me/withdrawal;", "Max-Age=0");
    }

    @Test
    void 앱의_탈퇴_확인은_탈퇴_화면으로_가고_그_코드로는_로그인하지_못한다() throws Exception {
        UUID user = member("724", UserStatus.ACTIVE);
        String location = callback(startWithdrawal("app"), "724").andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        assertThat(location).startsWith("scene://me/withdraw?code=");
        exchange(query(location).get("code"), VERIFIER).andExpect(status().isUnauthorized());
        assertThat(sessions(user, "APP")).isZero();

        // 처음 온 사람이 확인해도 가입 토큰을 주지 않는다
        location = callback(startWithdrawal("app"), "9999").andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        exchange(query(location).get("code"), VERIFIER).andExpect(status().isUnauthorized());
        expectFailed(callback(startWithdrawal("app"), "fail-1"), "scene://me/withdraw?error=LOGIN_FAILED");
        expectFailed(callback(startWithdrawal("web"), "fail-1"), WEB + "/me/withdraw?error=LOGIN_FAILED");
    }

    @Test
    void 용도는_시작할_때_서명한_값만_믿는다() throws Exception {
        UUID user = member("725", UserStatus.ACTIVE);
        Started login = start("web", null);
        mockMvc.perform(get("/auth/kakao/callback").param("code", "725").param("state", login.state())
                        .param("purpose", "withdrawal").cookie(login.cookie()))
                .andExpect(header().string(HttpHeaders.LOCATION, WEB + "/"));
        assertThat(sessions(user, "WEB")).isEqualTo(1);
        mockMvc.perform(get("/auth/kakao/authorize").param("client", "web").param("purpose", "other"))
                .andExpect(status().isBadRequest());
    }

    private Started startWithdrawal(String client) throws Exception {
        return started(get("/auth/kakao/authorize").param("client", client).param("purpose", "withdrawal")
                .param("code_challenge", CHALLENGE));
    }

    private String accessCookie(String kakaoUserId) throws Exception {
        return value(cookie(setCookies(callback(start("web", null), kakaoUserId).andReturn()), AuthCookies.ACCESS));
    }

    private ResultActions withdraw(String access, String proof, String origin) throws Exception {
        return mockMvc.perform(post("/me/withdrawal").header(HttpHeaders.ORIGIN, origin)
                .cookie(new Cookie(AuthCookies.ACCESS, access), new Cookie(AuthCookies.WITHDRAWAL, proof))
                .contentType(MediaType.APPLICATION_JSON).content("{\"deletePosts\":false}"));
    }

    private String state(UUID user) {
        return jdbc.queryForObject("SELECT status FROM users WHERE public_id = ?", String.class, user);
    }

    @Test
    void 처음_온_사람은_가입_토큰_쿠키를_받고_가입_화면으로() throws Exception {
        MvcResult result = callback(start("web", null), "2001")
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, WEB + "/signup"))
                .andReturn();

        String signup = cookie(setCookies(result), AuthCookies.SIGNUP);
        assertThat(signup).contains("Path=/auth/signup;", "Max-Age=600", "HttpOnly");
        assertThat(cookie(setCookies(result), AuthCookies.ACCESS, false)).isNull();
        assertThat(signupTokens.read(value(signup)))
                .contains(new SignupTokens.SocialAccount(LoginProvider.KAKAO, "2001"));
        // 10분이 지나면 못 쓴다
        clock.advance(SignupTokens.LIFETIME);
        assertThat(signupTokens.read(value(signup))).isEmpty();
    }

    @Test
    void 가입_토큰은_Access_자리에서_통하지_않는다() throws Exception {
        MvcResult result = callback(start("web", null), "2002").andReturn();
        String signup = value(cookie(setCookies(result), AuthCookies.SIGNUP));

        mockMvc.perform(get("/actuator/health").header(HttpHeaders.AUTHORIZATION, "Bearer " + signup))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_ENDED"));
    }

    @Test
    void 콜백이_잘못되면_웹_로그인_실패_화면으로_가고_세션을_만들지_않는다() throws Exception {
        UUID user = member("1003", UserStatus.ACTIVE);
        String failed = WEB + "/login?error=LOGIN_FAILED";
        Started started = start("web", null);

        // state가 다름
        expectFailed(mockMvc.perform(get("/auth/kakao/callback").param("code", "1003").param("state", "x".repeat(43))
                .cookie(started.cookie())), failed);
        // 상태 쿠키 없음
        expectFailed(mockMvc.perform(get("/auth/kakao/callback").param("code", "1003")
                .param("state", started.state())), failed);
        // 사용자가 거절
        expectFailed(mockMvc.perform(get("/auth/kakao/callback").param("error", "access_denied")
                .param("state", started.state()).cookie(started.cookie())), failed);
        // 카카오 오류
        expectFailed(callback(started, "fail-1003"), failed);
        // 상태 쿠키 위조 (서명 없음)
        expectFailed(mockMvc.perform(get("/auth/kakao/callback").param("code", "1003").param("state", started.state())
                .cookie(new Cookie(AuthCookies.OAUTH, "e30.e30."))), failed);
        // 10분 지남
        clock.advance(BrowserLogin.STATE_LIFETIME);
        expectFailed(callback(started, "1003"), failed);

        assertThat(sessions(user, "WEB")).isZero();
    }

    @Test
    void 탈퇴_완료_회원의_로그인_수단이_남아_있어도_로그인시키지_않는다() throws Exception {
        UUID user = member("1004", UserStatus.ACTIVE);
        jdbc.update("UPDATE users SET status = 'WITHDRAWN', nickname = NULL WHERE public_id = ?", user);

        expectFailed(callback(start("web", null), "1004"), WEB + "/login?error=LOGIN_FAILED");
    }

    @Test
    void 정지_회원도_로그인은_된다() throws Exception {
        UUID user = member("1005", UserStatus.SUSPENDED);

        callback(start("web", null), "1005").andExpect(header().string(HttpHeaders.LOCATION, WEB + "/"));
        assertThat(sessions(user, "WEB")).isEqualTo(1);
    }

    // ── 앱 ──

    @Test
    void 앱은_일회용_코드를_받아_verifier와_함께_토큰으로_바꾼다() throws Exception {
        UUID user = member("3001", UserStatus.ACTIVE);
        MvcResult result = callback(start("app", null), "3001")
                .andExpect(status().isFound())
                .andReturn();
        String location = result.getResponse().getHeader(HttpHeaders.LOCATION);
        assertThat(location).startsWith("scene://auth?code=");
        assertThat(cookie(setCookies(result), AuthCookies.ACCESS, false)).isNull();
        String code = query(location).get("code");

        exchange(code, VERIFIER)
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.refreshToken").isString());
        assertThat(sessions(user, "APP")).isEqualTo(1);

        // 한 번만
        exchange(code, VERIFIER).andExpect(status().isUnauthorized());
        assertThat(sessions(user, "APP")).isEqualTo(1);
    }

    @Test
    void verifier가_틀리면_401이고_코드는_없어진다() throws Exception {
        member("3002", UserStatus.ACTIVE);
        String code = appCode("3002");

        exchange(code, "w".repeat(43)).andExpect(status().isUnauthorized());
        exchange(code, VERIFIER).andExpect(status().isUnauthorized());
    }

    @Test
    void 일회용_코드는_1분이_지나면_못_쓴다() throws Exception {
        member("3003", UserStatus.ACTIVE);
        String code = appCode("3003");
        clock.advance(ExchangeCodes.LIFETIME);

        exchange(code, VERIFIER).andExpect(status().isUnauthorized());
        // 만료 행은 다음 코드를 만들 때 지워진다
        appCode("3003");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM oauth_exchange_codes", Integer.class)).isEqualTo(1);
    }

    @Test
    void 앱에서_처음_온_사람은_가입_토큰을_본문으로() throws Exception {
        String code = appCode("4001");

        MvcResult result = exchange(code, VERIFIER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.signupTokenExpiresAt").isString())
                .andReturn();
        String signup = JsonPath.read(result.getResponse().getContentAsString(), "$.signupToken");
        assertThat(signupTokens.read(signup)).contains(new SignupTokens.SocialAccount(LoginProvider.KAKAO, "4001"));
    }

    @Test
    void 앱_콜백_실패는_앱_주소로() throws Exception {
        expectFailed(callback(start("app", null), "fail-1"), "scene://auth?error=LOGIN_FAILED");
    }

    @Test
    void 교환_본문이_비면_401() throws Exception {
        mockMvc.perform(post("/auth/app/exchange").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    // ── 도우미 ──

    private record Started(String state, String kakaoChallenge, Cookie cookie) {
    }

    private Started start(String client, String redirect) throws Exception {
        var request = get("/auth/kakao/authorize").param("client", client);
        if (client.equals("app")) {
            request.param("code_challenge", CHALLENGE);
        }
        if (redirect != null) {
            request.param("redirect", redirect);
        }
        return started(request);
    }

    private Started started(MockHttpServletRequestBuilder request) throws Exception {
        MvcResult result = mockMvc.perform(request).andExpect(status().isFound()).andReturn();
        Map<String, String> query = query(result.getResponse().getHeader(HttpHeaders.LOCATION));
        String cookie = value(cookie(setCookies(result), AuthCookies.OAUTH));
        return new Started(query.get("state"), query.get("code_challenge"), new Cookie(AuthCookies.OAUTH, cookie));
    }

    private ResultActions callback(Started started, String kakaoCode) throws Exception {
        return mockMvc.perform(get("/auth/kakao/callback").param("code", kakaoCode).param("state", started.state())
                .cookie(started.cookie()));
    }

    private String loginWebTo(String redirect) throws Exception {
        return callback(start("web", redirect), "1002").andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
    }

    private String appCode(String kakaoUserId) throws Exception {
        String location = callback(start("app", null), kakaoUserId).andReturn().getResponse()
                .getHeader(HttpHeaders.LOCATION);
        return query(location).get("code");
    }

    private ResultActions exchange(String code, String verifier) throws Exception {
        return mockMvc.perform(post("/auth/app/exchange").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\",\"codeVerifier\":\"" + verifier + "\"}"));
    }

    private static void expectFailed(ResultActions result, String location) throws Exception {
        result.andExpect(status().isFound()).andExpect(header().string(HttpHeaders.LOCATION, location));
        List<String> cookies = setCookies(result.andReturn());
        assertThat(cookie(cookies, AuthCookies.ACCESS, false)).isNull();
        assertThat(cookie(cookies, AuthCookies.SIGNUP, false)).isNull();
    }

    private UUID member(String kakaoUserId, UserStatus status) {
        UUID user = TestUsers.create(jdbc, tx, status);
        tx.executeWithoutResult(s -> jdbc.update("""
                INSERT INTO login_methods (user_id, provider, provider_user_id)
                SELECT id, 'KAKAO', ? FROM users WHERE public_id = ?
                """, kakaoUserId, user));
        return user;
    }

    private int sessions(UUID user, String client) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM login_sessions s JOIN users u ON u.id = s.user_id
                WHERE u.public_id = ? AND s.client = ?
                """, Integer.class, user, client);
    }

    private static Map<String, String> query(String uri) {
        return UriComponentsBuilder.fromUriString(uri).build().getQueryParams().toSingleValueMap();
    }

    private static List<String> setCookies(MvcResult result) {
        return result.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
    }

    private static String cookie(List<String> setCookies, String name) {
        return cookie(setCookies, name, true);
    }

    private static String cookie(List<String> setCookies, String name, boolean required) {
        String found = setCookies.stream().filter(c -> c.startsWith(name + "=")).findFirst().orElse(null);
        if (required) {
            assertThat(found).as(name).isNotNull();
        }
        return found;
    }

    private static String value(String setCookie) {
        return setCookie.substring(setCookie.indexOf('=') + 1, setCookie.indexOf(';'));
    }

    /** 인가 코드 = 카카오 회원번호. "fail"로 시작하면 카카오가 거절한 것으로 */
    static class FakeKakao implements KakaoClient {

        volatile String lastVerifier;
        volatile boolean reauthenticated;

        @Override
        public boolean configured() {
            return true;
        }

        @Override
        public String authorizeUrl(String state, String codeChallenge, boolean reauthenticate) {
            reauthenticated = reauthenticate;
            return "https://kauth.kakao.test/oauth/authorize?state=" + state + "&code_challenge=" + codeChallenge;
        }

        @Override
        public String fetchUserId(String code, String codeVerifier) {
            lastVerifier = codeVerifier;
            if (code.startsWith("fail")) {
                throw new KakaoLoginException("가짜 카카오 거절");
            }
            return code;
        }

        @Override
        public void unlink(String kakaoUserId) {
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeKakaoConfig {

        @Bean
        @Primary
        FakeKakao fakeKakao() {
            return new FakeKakao();
        }
    }
}
