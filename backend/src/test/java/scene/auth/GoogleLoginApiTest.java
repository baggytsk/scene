package scene.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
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
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import scene.TestcontainersConfiguration;
import scene.auth.google.GoogleClient;
import scene.common.security.AuthCookies;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestUsers;
import scene.support.TruncateTables;
import scene.user.LoginProvider;
import scene.user.UserStatus;

/**
 * 구글 로그인. 흐름은 카카오와 같은 코드라({@link KakaoLoginApiTest}) 여기서는 구글이 카카오와 섞이지 않는지를 본다.
 * 구글은 가짜({@link FakeGoogle}: 인가 코드 = 구글 회원 번호, "fail"로 시작하면 구글 오류).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class, GoogleLoginApiTest.FakeGoogleConfig.class})
@TestPropertySource(properties = {
        "scene.auth.web-url=" + GoogleLoginApiTest.WEB,
        "scene.web.allowed-origins=" + GoogleLoginApiTest.WEB})
@TruncateTables
@ExtendWith(MutableClock.Reset.class)
class GoogleLoginApiTest {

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
    SignupTokens signupTokens;

    @Autowired
    SignedTokens signed;

    @Test
    void 키가_있으면_앱과_웹이_버튼을_보인다() throws Exception {
        mockMvc.perform(get("/app/features")).andExpect(jsonPath("$.googleLogin").value(true));
    }

    @Test
    void 상태_쿠키는_구글_콜백에만_가고_가입한_회원은_웹으로_들어온다() throws Exception {
        UUID user = member(LoginProvider.GOOGLE, "1001");
        Started started = start("web", null);
        assertThat(started.setCookie()).contains("Path=/auth/google/callback;", "HttpOnly", "Secure", "SameSite=Lax");

        MvcResult result = callback(started, "1001").andExpect(header().string(HttpHeaders.LOCATION, WEB + "/")).andReturn();
        assertThat(cookie(result, AuthCookies.ACCESS)).isNotNull();
        assertThat(cookie(result, AuthCookies.OAUTH)).contains("Path=/auth/google/callback;", "Max-Age=0");
        assertThat(sessions(user)).isEqualTo(1);
    }

    @Test
    void 번호가_같아도_카카오_회원으로_들어가지_않고_가입으로_간다() throws Exception {
        UUID kakaoUser = member(LoginProvider.KAKAO, "1002");

        MvcResult result = callback(start("web", null), "1002")
                .andExpect(header().string(HttpHeaders.LOCATION, WEB + "/signup")).andReturn();
        assertThat(signupTokens.read(value(cookie(result, AuthCookies.SIGNUP))))
                .contains(new SignupTokens.SocialAccount(LoginProvider.GOOGLE, "1002"));
        assertThat(sessions(kakaoUser)).isZero();
    }

    @Test
    void 카카오에서_시작한_상태로_구글_콜백을_끝낼_수_없다() throws Exception {
        UUID user = member(LoginProvider.GOOGLE, "1003");
        String state = "s".repeat(43);
        String kakaoState = signed.sign("oauth-state+jwt", BrowserLogin.STATE_LIFETIME,
                Map.of("st", state, "cv", VERIFIER, "cl", "WEB", "wd", false)).token();

        mockMvc.perform(get("/auth/google/callback").param("code", "1003").param("state", state)
                        .cookie(new Cookie(AuthCookies.OAUTH, kakaoState)))
                .andExpect(header().string(HttpHeaders.LOCATION, WEB + "/login?error=LOGIN_FAILED"));
        assertThat(sessions(user)).isZero();
    }

    @Test
    void 앱은_같은_교환_주소로_토큰을_받고_처음이면_구글_가입_토큰을_받는다() throws Exception {
        UUID user = member(LoginProvider.GOOGLE, "1004");
        exchange(appCode(null, "1004")).andExpect(status().isOk()).andExpect(jsonPath("$.accessToken").isString());
        assertThat(sessions(user)).isEqualTo(1);

        String body = exchange(appCode(null, "9004")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(signupTokens.read(JsonPath.read(body, "$.signupToken")))
                .contains(new SignupTokens.SocialAccount(LoginProvider.GOOGLE, "9004"));
    }

    @Test
    void 구글이_거절하면_시작한_곳의_실패_화면으로() throws Exception {
        callback(start("app", null), "fail-1").andExpect(header().string(HttpHeaders.LOCATION, "scene://auth?error=LOGIN_FAILED"));
        callback(start("web", null), "fail-1").andExpect(header().string(HttpHeaders.LOCATION, WEB + "/login?error=LOGIN_FAILED"));
    }

    // ── 탈퇴 본인 확인 ──

    @Test
    void 구글_회원은_앱에서_구글로_확인하고_탈퇴한다() throws Exception {
        UUID user = member(LoginProvider.GOOGLE, "1005");
        String access = access("1005");
        mockMvc.perform(get("/me/withdrawal").header(HttpHeaders.AUTHORIZATION, "Bearer " + access))
                .andExpect(jsonPath("$.google").value(true)).andExpect(jsonPath("$.apple").value(false));

        // 다른 사람의 구글 계정으로는 안 된다
        member(LoginProvider.GOOGLE, "1006");
        withdrawApp(access, appCode("withdrawal", "1006")).andExpect(jsonPath("$.code").value("REAUTH_MISMATCH"));
        withdrawApp(access, appCode("withdrawal", "1005")).andExpect(status().isOk());
        assertThat(state(user)).isEqualTo("WITHDRAWAL_PENDING");
    }

    @Test
    void 카카오_회원은_번호가_같은_구글_계정으로_확인할_수_없다() throws Exception {
        UUID user = member(LoginProvider.GOOGLE, "1008");
        String access = access("1008");
        jdbc.update("UPDATE login_methods SET provider = 'KAKAO' WHERE provider_user_id = '1008'");
        withdrawApp(access, appCode("withdrawal", "1008")).andExpect(jsonPath("$.code").value("REAUTH_MISMATCH"));
        assertThat(state(user)).isEqualTo("ACTIVE");
    }

    @Test
    void 구글_회원은_웹에서_확인_쿠키로_탈퇴한다() throws Exception {
        UUID user = member(LoginProvider.GOOGLE, "1009");
        String access = value(cookie(callback(start("web", null), "1009").andReturn(), AuthCookies.ACCESS));
        MvcResult confirmed = callback(start("web", "withdrawal"), "1009")
                .andExpect(header().string(HttpHeaders.LOCATION, WEB + "/me/withdraw?confirmed=1")).andReturn();
        String proof = value(cookie(confirmed, AuthCookies.WITHDRAWAL));

        mockMvc.perform(post("/me/withdrawal").header(HttpHeaders.ORIGIN, WEB)
                .cookie(new Cookie(AuthCookies.ACCESS, access), new Cookie(AuthCookies.WITHDRAWAL, proof))
                .contentType(MediaType.APPLICATION_JSON).content("{\"deletePosts\":false}")).andExpect(status().isOk());
        assertThat(state(user)).isEqualTo("WITHDRAWAL_PENDING");
    }

    // ── 도우미 ──

    private record Started(String state, String setCookie) {
    }

    private Started start(String client, @Nullable String purpose) throws Exception {
        var request = get("/auth/google/authorize").param("client", client).param("code_challenge", CHALLENGE);
        if (purpose != null) {
            request.param("purpose", purpose);
        }
        MvcResult result = mockMvc.perform(request).andExpect(status().isFound()).andReturn();
        return new Started(param(result, "state"), cookie(result, AuthCookies.OAUTH));
    }

    private ResultActions callback(Started started, String code) throws Exception {
        return mockMvc.perform(get("/auth/google/callback").param("code", code).param("state", started.state())
                .cookie(new Cookie(AuthCookies.OAUTH, value(started.setCookie())))).andExpect(status().isFound());
    }

    private String appCode(@Nullable String purpose, String googleUserId) throws Exception {
        return param(callback(start("app", purpose), googleUserId).andReturn(), "code");
    }

    private ResultActions exchange(String code) throws Exception {
        return mockMvc.perform(post("/auth/app/exchange").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\",\"codeVerifier\":\"" + VERIFIER + "\",\"choosesWithdrawal\":true}"));
    }

    private String access(String googleUserId) throws Exception {
        return JsonPath.read(exchange(appCode(null, googleUserId)).andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    private ResultActions withdrawApp(String access, String code) throws Exception {
        return mockMvc.perform(post("/me/withdrawal").header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deletePosts\":false,\"kakao\":{\"code\":\"" + code + "\",\"codeVerifier\":\"" + VERIFIER + "\"}}"));
    }

    private UUID member(LoginProvider provider, String providerUserId) {
        UUID user = TestUsers.create(jdbc, tx, UserStatus.ACTIVE);
        tx.executeWithoutResult(s -> jdbc.update("""
                INSERT INTO login_methods (user_id, provider, provider_user_id)
                SELECT id, ?, ? FROM users WHERE public_id = ?
                """, provider.name(), providerUserId, user));
        return user;
    }

    private int sessions(UUID user) {
        return jdbc.queryForObject("SELECT count(*) FROM login_sessions s JOIN users u ON u.id = s.user_id WHERE u.public_id = ?",
                Integer.class, user);
    }

    private String state(UUID user) {
        return jdbc.queryForObject("SELECT status FROM users WHERE public_id = ?", String.class, user);
    }

    private static String param(MvcResult result, String name) {
        return UriComponentsBuilder.fromUriString(result.getResponse().getHeader(HttpHeaders.LOCATION)).build()
                .getQueryParams().getFirst(name);
    }

    private static String cookie(MvcResult result, String name) {
        List<String> cookies = result.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        return cookies.stream().filter(c -> c.startsWith(name + "=")).findFirst().orElse(null);
    }

    private static String value(String setCookie) {
        return setCookie.substring(setCookie.indexOf('=') + 1, setCookie.indexOf(';'));
    }

    /** 인가 코드 = 구글 회원 번호 */
    static class FakeGoogle implements GoogleClient {

        @Override
        public boolean configured() {
            return true;
        }

        @Override
        public String authorizeUrl(String state, String codeChallenge, boolean reauthenticate) {
            return "https://accounts.google.test/auth?state=" + state;
        }

        @Override
        public String fetchUserId(String code, String codeVerifier) {
            if (code.startsWith("fail")) {
                throw new SocialLoginException("가짜 구글 거절", null);
            }
            return code;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeGoogleConfig {

        @Bean
        @Primary
        FakeGoogle fakeGoogle() {
            return new FakeGoogle();
        }
    }
}
