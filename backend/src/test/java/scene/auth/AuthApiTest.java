package scene.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import scene.TestcontainersConfiguration;
import scene.common.security.AuthCookies;
import scene.common.web.RequestIdFilter;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/**
 * 진짜 토큰: Access 서명 · 만료 · 세션 확인, Refresh 회전 · 유예 · 재사용 감지, 로그아웃, 웹 쿠키 / 앱 본문.
 * 가짜 검증기(TestSecurityConfiguration)를 import하지 않는다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class, TestTokens.class})
@TestPropertySource(properties = "scene.web.allowed-origins=" + AuthApiTest.WEB)
@TruncateTables
@ExtendWith(MutableClock.Reset.class)
class AuthApiTest {

    static final String WEB = "https://app.scene.test";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestTokens testTokens;

    @Autowired
    AccessTokens accessTokens;

    @Autowired
    SecretKey accessTokenKey;

    // ── Access ──

    @Test
    void 진짜_Access로_필터를_끝까지_통과한다() throws Exception {
        TestTokens.Login login = app();

        mockMvc.perform(get("/me").header(HttpHeaders.AUTHORIZATION, bearer(login.accessToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicId").value(login.userPublicId().toString()));
    }

    @Test
    void Access는_30분까지_통하고_그_뒤는_TOKEN_EXPIRED() throws Exception {
        TestTokens.Login login = app();

        clock.advance(Duration.ofMinutes(30).minusSeconds(1));
        mockMvc.perform(me(login.accessToken())).andExpect(status().isOk());

        clock.advance(Duration.ofSeconds(1));
        expectProblem(mockMvc.perform(me(login.accessToken())), 401, "TOKEN_EXPIRED");
    }

    @Test
    void 만료가_59초_지난_토큰도_TOKEN_EXPIRED() throws Exception {
        // 기본 만료 검사(60초 오차)가 다시 끼어들면 여기서 위조(SESSION_ENDED)로 바뀐다
        TestTokens.Login login = app();
        clock.advance(Duration.ofMinutes(30).plusSeconds(59));

        expectProblem(mockMvc.perform(me(login.accessToken())), 401, "TOKEN_EXPIRED");
    }

    @Test
    void 형식이_다른_토큰은_모두_401_SESSION_ENDED() throws Exception {
        TestTokens.Login login = app();
        JwtClaimsSet claims = claims(login, AccessTokens.ISSUER);
        SecretKey otherKey = new SecretKeySpec(new byte[32], "HmacSHA256");

        List<String> tokens = List.of(
                sign(accessTokenKey, JwsHeader.with(MacAlgorithm.HS256).build(), claims),
                sign(accessTokenKey, JwsHeader.with(MacAlgorithm.HS256).type("JWT").build(), claims),
                sign(accessTokenKey, JwsHeader.with(MacAlgorithm.HS256).type(AccessTokens.TYPE).build(),
                        claims(login, "other")),
                sign(otherKey, JwsHeader.with(MacAlgorithm.HS256).type(AccessTokens.TYPE).build(), claims),
                hs512(login),
                unsigned(login),
                "not-a-jwt");
        for (String token : tokens) {
            expectProblem(mockMvc.perform(me(token)), 401, "SESSION_ENDED");
        }
    }

    @Test
    void 다른_회원의_세션을_실은_Access는_401() throws Exception {
        TestTokens.Login mine = app();
        TestTokens.Login other = app();
        String token = accessTokens.issue(mine.userPublicId(), other.sessionPublicId()).token();

        expectProblem(mockMvc.perform(me(token)), 401, "SESSION_ENDED");
    }

    @Test
    void 절대_수명이_지난_세션의_Access는_401() throws Exception {
        TestTokens.Login login = app();
        clock.advance(LoginSession.SESSION_LIFETIME);
        String fresh = accessTokens.issue(login.userPublicId(), login.sessionPublicId()).token();

        expectProblem(mockMvc.perform(me(fresh)), 401, "SESSION_ENDED");
    }

    // ── 회전 ──

    @Test
    void 앱은_본문으로_새_토큰을_받고_새_토큰으로_다시_회전한다() throws Exception {
        TestTokens.Login login = app();

        MvcResult first = refreshApp(login.refreshToken())
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.refreshTokenExpiresAt").value(MutableClock.BASE.plus(LoginSession.REFRESH_LIFETIME).toString()))
                .andReturn();
        String next = refreshTokenOf(first);
        assertThat(next).isNotEqualTo(login.refreshToken()).startsWith(login.sessionPublicId() + ".");
        mockMvc.perform(me(JsonPath.read(first.getResponse().getContentAsString(), "$.accessToken")))
                .andExpect(status().isOk());

        clock.advance(Duration.ofMinutes(1));
        refreshApp(next).andExpect(status().isOk());
    }

    @Test
    void 직전_토큰은_10초_안이면_몇_번이든_새_토큰을_준다() throws Exception {
        TestTokens.Login login = app();
        refreshApp(login.refreshToken()).andExpect(status().isOk());

        clock.advance(Duration.ofSeconds(5));
        refreshApp(login.refreshToken()).andExpect(status().isOk());
        clock.advance(Duration.ofSeconds(5));
        refreshApp(login.refreshToken()).andExpect(status().isOk());

        assertThat(revokeReason(login)).isNull();
    }

    @Test
    void 직전_토큰이_10초_뒤에_오면_세션을_끊고_같은_Access도_401() throws Exception {
        TestTokens.Login login = app();
        refreshApp(login.refreshToken()).andExpect(status().isOk());

        clock.advance(Duration.ofSeconds(11));
        expectProblem(refreshApp(login.refreshToken()), 401, "UNAUTHORIZED");

        // 401은 커밋된 뒤에 나간다 (롤백되면 세션이 살아 있다)
        assertThat(revokeReason(login)).isEqualTo("REUSE_DETECTED");
        expectProblem(mockMvc.perform(me(login.accessToken())), 401, "SESSION_ENDED");
    }

    @Test
    void 유예로_밀려난_토큰이_오면_세션을_끊는다() throws Exception {
        // 사용자가 T0 → T1로 회전한 뒤 공격자가 훔친 T0을 10초 안에 써서 T2를 받은 경우: 사용자의 T1이 밀려난다
        TestTokens.Login login = app();
        String t1 = refreshTokenOf(refreshApp(login.refreshToken()).andReturn());
        clock.advance(Duration.ofSeconds(3));
        refreshApp(login.refreshToken()).andExpect(status().isOk());

        clock.advance(Duration.ofMinutes(30));
        expectProblem(refreshApp(t1), 401, "UNAUTHORIZED");
        assertThat(revokeReason(login)).isEqualTo("REUSE_DETECTED");
    }

    @Test
    void 두_세대_전_토큰이나_무작위_부분이_틀린_토큰도_세션을_끊는다() throws Exception {
        TestTokens.Login old = app();
        String t1 = refreshTokenOf(refreshApp(old.refreshToken()).andReturn());
        clock.advance(Duration.ofMinutes(30));
        refreshApp(t1).andExpect(status().isOk());

        expectProblem(refreshApp(old.refreshToken()), 401, "UNAUTHORIZED");
        assertThat(revokeReason(old)).isEqualTo("REUSE_DETECTED");

        TestTokens.Login guessed = app();
        expectProblem(refreshApp(guessed.sessionPublicId() + "." + "A".repeat(43)), 401, "UNAUTHORIZED");
        assertThat(revokeReason(guessed)).isEqualTo("REUSE_DETECTED");
    }

    @Test
    void 형식이_틀린_토큰과_없는_세션은_401이고_아무것도_바꾸지_않는다() throws Exception {
        TestTokens.Login login = app();
        String sid = login.sessionPublicId().toString();
        String secret = login.refreshToken().substring(login.refreshToken().indexOf('.') + 1);

        List<String> tokens = List.of(
                "garbage",
                sid,
                sid + ".short",
                sid + "." + secret + "A",
                sid + "." + secret.substring(0, 42) + "*",
                "1-1-1-1-1." + secret,
                UUID.randomUUID() + "." + secret);
        for (String token : tokens) {
            expectProblem(refreshApp(token), 401, "UNAUTHORIZED");
        }

        assertThat(revokeReason(login)).isNull();
        refreshApp(login.refreshToken()).andExpect(status().isOk());
    }

    @Test
    void Refresh가_14일_지나면_401이고_세션은_끊지_않는다() throws Exception {
        TestTokens.Login login = app();
        clock.advance(LoginSession.REFRESH_LIFETIME);

        expectProblem(refreshApp(login.refreshToken()), 401, "UNAUTHORIZED");
        assertThat(revokeReason(login)).isNull();
    }

    @Test
    void 회전해도_Refresh_만료는_세션_절대_수명을_넘지_않는다() throws Exception {
        TestTokens.Login login = app();
        String token = login.refreshToken();
        for (int i = 0; i < 6; i++) {
            clock.advance(Duration.ofDays(13));
            token = refreshTokenOf(refreshApp(token).andExpect(status().isOk()).andReturn());
        }
        clock.advance(Duration.ofDays(7));

        refreshApp(token).andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshTokenExpiresAt")
                        .value(MutableClock.BASE.plus(LoginSession.SESSION_LIFETIME).toString()));
    }

    @Test
    void 정지_회원은_refresh되고_탈퇴_완료_회원은_401() throws Exception {
        TestTokens.Login suspended = testTokens.login(UserStatus.SUSPENDED, ClientType.APP);
        refreshApp(suspended.refreshToken()).andExpect(status().isOk());

        TestTokens.Login withdrawn = app();
        jdbc.update("UPDATE users SET status = 'WITHDRAWN', nickname = NULL WHERE public_id = ?",
                withdrawn.userPublicId());
        expectProblem(refreshApp(withdrawn.refreshToken()), 401, "UNAUTHORIZED");
    }

    @Test
    void 웹_세션_토큰을_본문으로_보내면_401이고_토큰은_그대로_쓸_수_있다() throws Exception {
        TestTokens.Login web = testTokens.login(UserStatus.ACTIVE, ClientType.WEB);

        expectProblem(refreshApp(web.refreshToken()), 401, "UNAUTHORIZED");
        assertThat(revokeReason(web)).isNull();
        refreshWeb(web.refreshToken()).andExpect(status().isOk());
    }

    // ── 웹 쿠키 ──

    @Test
    void 웹은_쿠키로_받고_본문에는_만료_시각만() throws Exception {
        TestTokens.Login web = testTokens.login(UserStatus.ACTIVE, ClientType.WEB);

        MvcResult result = refreshWeb(web.refreshToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(jsonPath("$.accessTokenExpiresAt").isString())
                .andReturn();

        List<String> cookies = result.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        long maxAge = LoginSession.REFRESH_LIFETIME.toSeconds();
        assertThat(cookies).hasSize(2);
        assertThat(cookie(cookies, AuthCookies.ACCESS)).contains("Path=/;", "Max-Age=" + maxAge, "Secure",
                "HttpOnly", "SameSite=Lax");
        assertThat(cookie(cookies, AuthCookies.REFRESH)).contains("Path=/auth;", "Max-Age=" + maxAge, "Secure",
                "HttpOnly", "SameSite=Lax");
        // Access 쿠키로도 요청이 통과한다
        String access = cookieValue(cookie(cookies, AuthCookies.ACCESS));
        mockMvc.perform(get("/me").cookie(new Cookie(AuthCookies.ACCESS, access))).andExpect(status().isOk());
    }

    @Test
    void Refresh_쿠키와_다른_출처면_refresh도_로그아웃도_403() throws Exception {
        TestTokens.Login web = testTokens.login(UserStatus.ACTIVE, ClientType.WEB);
        Cookie cookie = new Cookie(AuthCookies.REFRESH, web.refreshToken());

        expectProblem(mockMvc.perform(post("/auth/refresh").cookie(cookie).header(HttpHeaders.ORIGIN,
                "https://evil.example")), 403, "ORIGIN_NOT_ALLOWED");
        expectProblem(mockMvc.perform(post("/auth/logout").cookie(cookie)), 403, "ORIGIN_NOT_ALLOWED");
        assertThat(revokeReason(web)).isNull();
    }

    // ── 로그아웃 ──

    @Test
    void 로그아웃하면_같은_Access가_바로_401() throws Exception {
        TestTokens.Login login = app();

        logoutApp(login.refreshToken()).andExpect(status().isNoContent())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));

        assertThat(revokeReason(login)).isEqualTo("LOGOUT");
        expectProblem(mockMvc.perform(me(login.accessToken())), 401, "SESSION_ENDED");
        expectProblem(mockMvc.perform(get("/actuator/health")
                .header(HttpHeaders.AUTHORIZATION, bearer(login.accessToken()))), 401, "SESSION_ENDED");
        expectProblem(refreshApp(login.refreshToken()), 401, "UNAUTHORIZED");
    }

    @Test
    void 로그아웃은_무엇이_와도_204() throws Exception {
        logoutApp("garbage").andExpect(status().isNoContent());
        logoutApp(UUID.randomUUID() + "." + "A".repeat(43)).andExpect(status().isNoContent());
        mockMvc.perform(post("/auth/logout")).andExpect(status().isNoContent());
    }

    @Test
    void 해시가_틀린_로그아웃은_재사용으로_끊고_이미_끊긴_세션은_사유를_바꾸지_않는다() throws Exception {
        TestTokens.Login login = app();

        logoutApp(login.sessionPublicId() + "." + "A".repeat(43)).andExpect(status().isNoContent());
        assertThat(revokeReason(login)).isEqualTo("REUSE_DETECTED");

        logoutApp(login.refreshToken()).andExpect(status().isNoContent());
        assertThat(revokeReason(login)).isEqualTo("REUSE_DETECTED");
    }

    @Test
    void 웹_로그아웃은_두_쿠키를_같은_Path로_지운다() throws Exception {
        TestTokens.Login web = testTokens.login(UserStatus.ACTIVE, ClientType.WEB);

        MvcResult result = mockMvc.perform(post("/auth/logout")
                        .cookie(new Cookie(AuthCookies.REFRESH, web.refreshToken()))
                        .header(HttpHeaders.ORIGIN, WEB))
                .andExpect(status().isNoContent())
                .andReturn();

        List<String> cookies = result.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(cookie(cookies, AuthCookies.ACCESS)).contains("Path=/;", "Max-Age=0");
        assertThat(cookie(cookies, AuthCookies.REFRESH)).contains("Path=/auth;", "Max-Age=0");
        assertThat(revokeReason(web)).isEqualTo("LOGOUT");
    }

    @Test
    void 끊긴_웹_세션의_쿠키는_401과_함께_지워_둘러보기로_돌아간다() throws Exception {
        TestTokens.Login web = testTokens.login(UserStatus.ACTIVE, ClientType.WEB);
        Cookie access = new Cookie(AuthCookies.ACCESS, web.accessToken());
        mockMvc.perform(post("/auth/logout")
                .cookie(new Cookie(AuthCookies.REFRESH, web.refreshToken()))
                .header(HttpHeaders.ORIGIN, WEB)).andExpect(status().isNoContent());

        MvcResult result = mockMvc.perform(get("/clubs").cookie(access)).andExpect(status().isUnauthorized())
                .andReturn();

        List<String> cookies = result.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(cookie(cookies, AuthCookies.ACCESS)).contains("Path=/;", "Max-Age=0");
        assertThat(cookie(cookies, AuthCookies.REFRESH)).contains("Path=/auth;", "Max-Age=0");
    }

    // ── 카카오 키가 없을 때 ──

    @Test
    void 카카오_키가_없으면_카카오_경로만_503() throws Exception {
        expectProblem(mockMvc.perform(get("/auth/kakao/authorize").param("client", "web")), 503,
                "SERVICE_UNAVAILABLE");
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    // ── 도우미 ──

    private TestTokens.Login app() {
        return testTokens.login(UserStatus.ACTIVE, ClientType.APP);
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private static RequestBuilder me(String accessToken) {
        return get("/me").header(HttpHeaders.AUTHORIZATION, bearer(accessToken));
    }

    private ResultActions refreshApp(String refreshToken) throws Exception {
        return mockMvc.perform(post("/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + refreshToken + "\"}"));
    }

    private ResultActions refreshWeb(String refreshToken) throws Exception {
        return mockMvc.perform(post("/auth/refresh").cookie(new Cookie(AuthCookies.REFRESH, refreshToken))
                .header(HttpHeaders.ORIGIN, WEB));
    }

    private ResultActions logoutApp(String refreshToken) throws Exception {
        return mockMvc.perform(post("/auth/logout").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + refreshToken + "\"}"));
    }

    private static String refreshTokenOf(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.refreshToken");
    }

    private String revokeReason(TestTokens.Login login) {
        return jdbc.queryForObject("SELECT revoke_reason FROM login_sessions WHERE public_id = ?", String.class,
                login.sessionPublicId());
    }

    private static String cookie(List<String> setCookies, String name) {
        return setCookies.stream().filter(c -> c.startsWith(name + "=")).findFirst().orElseThrow();
    }

    private static String cookieValue(String setCookie) {
        return setCookie.substring(setCookie.indexOf('=') + 1, setCookie.indexOf(';'));
    }

    private JwtClaimsSet claims(TestTokens.Login login, String issuer) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        return JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(login.userPublicId().toString())
                .claim(AccessTokens.SESSION_CLAIM, login.sessionPublicId().toString())
                .issuedAt(now)
                .expiresAt(now.plus(AccessTokens.LIFETIME))
                .build();
    }

    private static String sign(SecretKey key, JwsHeader header, JwtClaimsSet claims) {
        return NimbusJwtEncoder.withSecretKey(key).build()
                .encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    /** 다른 HMAC 알고리즘 (Spring 인코더는 비밀 키에 HS256만 골라서 Nimbus로 직접 서명) */
    private String hs512(TestTokens.Login login) throws Exception {
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.HS512)
                        .type(new JOSEObjectType(AccessTokens.TYPE)).build(),
                new JWTClaimsSet.Builder()
                        .issuer(AccessTokens.ISSUER)
                        .subject(login.userPublicId().toString())
                        .claim(AccessTokens.SESSION_CLAIM, login.sessionPublicId().toString())
                        .expirationTime(Date.from(clock.instant().plus(AccessTokens.LIFETIME)))
                        .build());
        jwt.sign(new MACSigner(new byte[64]));
        return jwt.serialize();
    }

    /** alg: none, 서명 없음 */
    private String unsigned(TestTokens.Login login) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        String header = encoder.encodeToString("{\"alg\":\"none\",\"typ\":\"access+jwt\"}"
                .getBytes(StandardCharsets.UTF_8));
        long exp = clock.instant().plus(AccessTokens.LIFETIME).getEpochSecond();
        String payload = encoder.encodeToString(("{\"iss\":\"scene\",\"sub\":\"" + login.userPublicId()
                + "\",\"sid\":\"" + login.sessionPublicId() + "\",\"exp\":" + exp + "}")
                .getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + ".";
    }

    private static void expectProblem(ResultActions result, int status, String code) throws Exception {
        String headerId = result.andReturn().getResponse().getHeader(RequestIdFilter.HEADER);
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.requestId").value(headerId));
    }
}
