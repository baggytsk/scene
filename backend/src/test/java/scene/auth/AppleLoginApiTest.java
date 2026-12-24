package scene.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.stream.Collectors;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.auth.apple.AppleIdentityTokens;
import scene.auth.apple.AppleLoginException;
import scene.auth.apple.AppleProperties;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestUsers;
import scene.support.TruncateTables;
import scene.user.LoginProvider;
import scene.user.Terms;
import scene.user.UserStatus;
import tools.jackson.databind.json.JsonMapper;

/** 애플 로그인. 애플 공개 키는 이 테스트가 만든 키로 바꾸고({@link FakeAppleKeys}), 검증은 진짜 코드가 한다 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class, AppleLoginApiTest.FakeAppleKeys.class})
@TruncateTables
@ExtendWith(MutableClock.Reset.class)
class AppleLoginApiTest {

    /** application.yml의 정식 앱 ID */
    private static final String APP = "kr.co.thescene.app";
    private static final String ISSUER = "https://appleid.apple.com";
    private static final String SUB = "001234.abcdef0123456789.0101";
    private static final RSAKey APPLE_KEY = rsa("apple-1");

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    MutableClock clock;

    @Autowired
    SignupTokens signupTokens;

    @Test
    void 가입한_회원은_토큰을_본문으로_받는다() throws Exception {
        UUID user = member(SUB, UserStatus.ACTIVE);
        String nonce = Pkce.randomValue();

        login(token(nonce), nonce)
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.refreshToken").isString())
                .andExpect(jsonPath("$.signupToken").doesNotExist());
        assertThat(sessions(user)).isEqualTo(1);
    }

    @Test
    void 처음_온_사람은_가입_토큰으로_가입하고_다시_로그인하면_같은_회원이다() throws Exception {
        String first = Pkce.randomValue();
        MvcResult result = login(token(first), first)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andReturn();
        String signup = JsonPath.read(result.getResponse().getContentAsString(), "$.signupToken");
        assertThat(signupTokens.read(signup)).contains(new SignupTokens.SocialAccount(LoginProvider.APPLE, SUB));

        String agreements = Arrays.stream(Terms.values())
                .map(t -> "{\"type\":\"" + t.name() + "\",\"version\":\"" + t.version() + "\"}")
                .collect(Collectors.joining(","));
        mockMvc.perform(post("/auth/signup").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"signupToken\":\"" + signup + "\",\"nickname\":\"사과\",\"agreements\":[" + agreements + "]}"))
                .andExpect(status().isCreated());

        String second = Pkce.randomValue();
        login(token(second), second).andExpect(status().isOk()).andExpect(jsonPath("$.accessToken").isString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM login_methods WHERE provider = 'APPLE'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void 애플과_카카오의_번호가_같아도_다른_사람이다() throws Exception {
        UUID kakao = TestUsers.create(jdbc, tx, UserStatus.ACTIVE);
        connect(kakao, "KAKAO", SUB);
        String nonce = Pkce.randomValue();

        login(token(nonce), nonce).andExpect(status().isOk()).andExpect(jsonPath("$.signupToken").isString());
    }

    @Test
    void 서명이_위조되면_401() throws Exception {
        member(SUB, UserStatus.ACTIVE);
        String nonce = Pkce.randomValue();
        JWTClaimsSet claims = claims(nonce).build();

        // 같은 키 번호로 다른 키가 서명
        rejected(sign(rsa("apple-1"), claims), nonce);
        // 서명 뒤 내용을 바꿈
        String[] real = sign(APPLE_KEY, claims).split("\\.");
        String[] other = sign(APPLE_KEY, claims(nonce).subject("000000.other.0000").build()).split("\\.");
        rejected(real[0] + "." + other[1] + "." + real[2], nonce);
        // 서명 없음
        rejected("eyJhbGciOiJub25lIn0." + real[1] + ".", nonce);
        // 공개 키를 대칭 키처럼 써서 HS256으로 서명
        SignedJWT hs = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS256).keyID("apple-1").build(), claims);
        hs.sign(new MACSigner(APPLE_KEY.toRSAPublicKey().getEncoded()));
        rejected(hs.serialize(), nonce);
        rejected("아무 글", nonce);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM login_sessions", Integer.class)).isZero();
    }

    @Test
    void 다른_앱이나_다른_발급자의_토큰은_401() throws Exception {
        String nonce = Pkce.randomValue();
        rejected(token(nonce, c -> c.audience("com.other.app")), nonce);
        rejected(token(nonce, c -> c.audience("com.baggytsk.scene.dev")), nonce);
        rejected(token(nonce, c -> c.audience((String) null)), nonce);
        rejected(token(nonce, c -> c.issuer("https://appleid.apple.com.evil.test")), nonce);
        rejected(token(nonce, c -> c.subject(null)), nonce);
    }

    @Test
    void 만료됐거나_발급된_지_오래됐거나_시각이_없으면_401() throws Exception {
        Instant now = clock.instant();
        String nonce = Pkce.randomValue();
        rejected(token(nonce, c -> c.expirationTime(Date.from(now.minusSeconds(61)))), nonce);
        rejected(token(nonce, c -> c.expirationTime(null)), nonce);
        // 만료는 남았지만 발급된 지 11분 (오차 60초 포함)
        rejected(token(nonce, c -> c.issueTime(Date.from(now.minus(Duration.ofMinutes(11))))), nonce);
        rejected(token(nonce, c -> c.issueTime(Date.from(now.plusSeconds(61)))), nonce);
        // 경계 안쪽은 된다
        login(token(nonce, c -> c.issueTime(Date.from(now.minus(Duration.ofMinutes(10))))), nonce)
                .andExpect(status().isOk());
    }

    @Test
    void nonce가_다르거나_없으면_401() throws Exception {
        String nonce = Pkce.randomValue();
        rejected(token(nonce), Pkce.randomValue());
        rejected(token(nonce), Pkce.challenge(nonce));
        rejected(token(nonce, c -> c.claim("nonce", null)), nonce);
        // 원래 값을 그대로 애플에 넘긴 토큰은 받지 않는다
        rejected(token(nonce, c -> c.claim("nonce", nonce)), nonce);
        mockMvc.perform(post("/auth/apple/token").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void 같은_토큰을_다시_보내면_401() throws Exception {
        UUID user = member(SUB, UserStatus.ACTIVE);
        String nonce = Pkce.randomValue();
        String token = token(nonce);

        login(token, nonce).andExpect(status().isOk());
        rejected(token, nonce);
        // 받아 주는 시간이 끝날 때까지 계속
        clock.advance(Duration.ofMinutes(10));
        rejected(token, nonce);
        assertThat(sessions(user)).isEqualTo(1);

        // 지난 nonce는 다음 로그인 때 지워진다
        clock.advance(Duration.ofMinutes(5));
        rejected(token, nonce);
        String next = Pkce.randomValue();
        login(token(next), next).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM used_login_nonces", Integer.class)).isEqualTo(1);
    }

    @Test
    void 같은_토큰이_동시에_와도_한쪽만_된다() throws Exception {
        UUID user = member(SUB, UserStatus.ACTIVE);
        String nonce = Pkce.randomValue();
        String token = token(nonce);
        Callable<Integer> once = () -> login(token, nonce).andReturn().getResponse().getStatus();

        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            List<Integer> statuses = pool.invokeAll(List.of(once, once, once, once)).stream()
                    .map(f -> f.resultNow()).sorted().toList();
            assertThat(statuses).containsExactly(200, 401, 401, 401);
        }
        assertThat(sessions(user)).isEqualTo(1);
    }

    @Test
    void 정지_회원은_로그인되고_탈퇴_완료_회원은_안_된다() throws Exception {
        UUID user = member(SUB, UserStatus.SUSPENDED);
        String nonce = Pkce.randomValue();
        login(token(nonce), nonce).andExpect(status().isOk());

        jdbc.update("UPDATE users SET status = 'WITHDRAWN', nickname = NULL WHERE public_id = ?", user);
        String next = Pkce.randomValue();
        rejected(token(next), next);
    }

    @Test
    void 공개_키를_읽지_못하면_토큰_탓이_아니라고_알린다() {
        AppleIdentityTokens tokens = new AppleIdentityTokens(new AppleProperties(List.of(APP), null, null, null), clock,
                URI.create("http://127.0.0.1:1/keys"));
        String nonce = Pkce.randomValue();

        assertThatThrownBy(() -> tokens.verify(token(nonce)))
                .isInstanceOfSatisfying(AppleLoginException.class, e -> assertThat(e.unavailable()).isTrue());
    }

    // ── 도우미 ──

    private ResultActions login(String token, String nonce) throws Exception {
        return mockMvc.perform(post("/auth/apple/token").contentType(MediaType.APPLICATION_JSON)
                .content(new JsonMapper()
                        .writeValueAsString(Map.of("identityToken", token, "nonce", nonce))));
    }

    private void rejected(String token, String nonce) throws Exception {
        login(token, nonce).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    private String token(String nonce) throws JOSEException {
        return token(nonce, c -> { });
    }

    private String token(String nonce, Consumer<JWTClaimsSet.Builder> change) throws JOSEException {
        JWTClaimsSet.Builder claims = claims(nonce);
        change.accept(claims);
        return sign(APPLE_KEY, claims.build());
    }

    private JWTClaimsSet.Builder claims(String nonce) {
        Instant now = clock.instant();
        return new JWTClaimsSet.Builder().issuer(ISSUER).audience(APP).subject(SUB)
                .issueTime(Date.from(now)).expirationTime(Date.from(now.plus(Duration.ofDays(1))))
                .claim("nonce", Pkce.challenge(nonce)).claim("nonce_supported", true);
    }

    private static String sign(RSAKey key, JWTClaimsSet claims) throws JOSEException {
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private static RSAKey rsa(String keyId) {
        try {
            return new RSAKeyGenerator(2048).keyID(keyId).algorithm(JWSAlgorithm.RS256).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private UUID member(String appleUserId, UserStatus status) {
        UUID user = TestUsers.create(jdbc, tx, status);
        connect(user, "APPLE", appleUserId);
        return user;
    }

    private void connect(UUID user, String provider, String providerUserId) {
        tx.executeWithoutResult(s -> jdbc.update("""
                INSERT INTO login_methods (user_id, provider, provider_user_id)
                SELECT id, ?, ? FROM users WHERE public_id = ?
                """, provider, providerUserId, user));
    }

    private int sessions(UUID user) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM login_sessions s JOIN users u ON u.id = s.user_id
                WHERE u.public_id = ? AND s.client = 'APP'
                """, Integer.class, user);
    }

    /** 애플의 {@code /auth/keys}를 흉내 내는 작은 서버 */
    @TestConfiguration(proxyBeanMethods = false)
    static class FakeAppleKeys {

        @Bean(destroyMethod = "")
        HttpServer appleKeyServer() throws Exception {
            byte[] body = new JWKSet(APPLE_KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/keys", exchange -> {
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        }

        @Bean
        @Primary
        AppleIdentityTokens testAppleIdentityTokens(AppleProperties properties, MutableClock clock, HttpServer server) {
            return new AppleIdentityTokens(properties, clock,
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/keys"));
        }
    }
}
