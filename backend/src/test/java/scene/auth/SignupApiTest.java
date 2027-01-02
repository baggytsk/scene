package scene.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.common.security.AuthCookies;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.LoginProvider;
import scene.user.Terms;
import scene.user.UserStatus;

/** 가입 API: 진짜 가입 토큰 · 필터 체인 · DB */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class, TestTokens.class})
@TestPropertySource(properties = "scene.web.allowed-origins=" + SignupApiTest.WEB)
@TruncateTables
@ExtendWith(MutableClock.Reset.class)
class SignupApiTest {

    static final String WEB = "https://app.scene.test";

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

    @Autowired
    TestTokens testTokens;

    // ── 성공 ──

    @Test
    void 앱은_본문_토큰으로_가입하고_바로_내_정보를_본다() throws Exception {
        String token = signupToken("kakao-1");

        String body = signup(json(token, "남진", "남진", "춤춰요", currentTerms()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.refreshToken").isString())
                .andReturn().getResponse().getContentAsString();
        String access = JsonPath.read(body, "$.accessToken");

        mockMvc.perform(get("/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("남진"))
                .andExpect(jsonPath("$.realName").value("남진"))
                .andExpect(jsonPath("$.bio").value("춤춰요"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.nicknameChangeableAt").isEmpty());
        assertThat(jdbc.queryForObject("SELECT provider || ':' || provider_user_id FROM login_methods", String.class))
                .isEqualTo("KAKAO:kakao-1");
        assertThat(jdbc.queryForList("SELECT type || '@' || version FROM terms_agreements ORDER BY type", String.class))
                .containsExactly("AGE_14@2026-12-01", "PRIVACY_POLICY@2027-01-2", "TERMS_OF_SERVICE@2027-01");
        assertThat(jdbc.queryForObject("SELECT client FROM login_sessions", String.class)).isEqualTo("APP");
    }

    @Test
    void 웹은_가입_쿠키로_가입하고_세션_쿠키를_받으며_가입_쿠키는_지운다() throws Exception {
        String token = signupToken("kakao-1");

        ResultActions result = mockMvc.perform(post("/auth/signup")
                        .cookie(new Cookie(AuthCookies.SIGNUP, token))
                        .header(HttpHeaders.ORIGIN, WEB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(null, "남진", null, null, currentTerms())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.accessTokenExpiresAt").isString());

        List<String> cookies = result.andReturn().getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(cookies).hasSize(3);
        assertThat(cookies).anySatisfy(c -> assertThat(c).startsWith(AuthCookies.SIGNUP + "=;")
                .contains("Path=/auth/signup;", "Max-Age=0"));
        String access = cookies.stream().filter(c -> c.startsWith(AuthCookies.ACCESS + "=")).findFirst().orElseThrow();
        access = access.substring(AuthCookies.ACCESS.length() + 1, access.indexOf(';'));
        mockMvc.perform(get("/me").cookie(new Cookie(AuthCookies.ACCESS, access))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT client FROM login_sessions", String.class)).isEqualTo("WEB");
    }

    @Test
    void 실명_소개_없이도_가입하고_NFD_닉네임은_NFC로_저장한다() throws Exception {
        String nfd = "남진"; // 남진 (자모 분리)

        signup(json(signupToken("kakao-1"), "  " + nfd + " ", "", null, currentTerms()))
                .andExpect(status().isCreated());

        assertThat(jdbc.queryForObject("SELECT nickname FROM users", String.class)).isEqualTo("남진");
        assertThat(jdbc.queryForObject("SELECT real_name IS NULL AND bio IS NULL FROM users", Boolean.class)).isTrue();
    }

    // ── 입력 규칙 ──

    @ParameterizedTest
    @ValueSource(strings = {"a", "가나다라마바사아자차카타파", "남진!", "남 진", "관리자1", "Admin7", "theSCENE"})
    void 규칙에_맞지_않는_닉네임은_400(String nickname) throws Exception {
        expectProblem(signup(json(signupToken("kakao-1"), nickname, null, null, currentTerms())), 400,
                "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[0].field").value("nickname"));
        assertThat(count("users")).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"남진1", "Nam진", "남", "Nam  Jin", "남-진"})
    void 규칙에_맞지_않는_실명은_400(String realName) throws Exception {
        expectProblem(signup(json(signupToken("kakao-1"), "남진", realName, null, currentTerms())), 400,
                "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[0].field").value("realName"));
    }

    @Test
    void 영문_실명은_단어_사이_공백_한_칸을_받는다() throws Exception {
        signup(json(signupToken("kakao-1"), "남진", "Nam Jin", null, currentTerms())).andExpect(status().isCreated());
    }

    @Test
    void 대소문자만_다른_닉네임은_409_NICKNAME_TAKEN() throws Exception {
        signup(json(signupToken("kakao-1"), "Baggy", null, null, currentTerms())).andExpect(status().isCreated());

        expectProblem(signup(json(signupToken("kakao-2"), "baggy", null, null, currentTerms())), 409,
                "NICKNAME_TAKEN");
        assertThat(count("users")).isEqualTo(1);
    }

    @Test
    void 필수_약관이_빠지거나_옛_버전이면_400_TERMS_NOT_AGREED() throws Exception {
        String missing = "[{\"type\":\"TERMS_OF_SERVICE\",\"version\":\"2027-01\"}]";
        expectProblem(signup(json(signupToken("kakao-1"), "남진", null, null, missing)), 400, "TERMS_NOT_AGREED");

        String old = currentTerms().replaceFirst("2026-12-01", "2026-01-01");
        expectProblem(signup(json(signupToken("kakao-1"), "남진", null, null, old)), 400, "TERMS_NOT_AGREED");
        assertThat(count("users")).isZero();
    }

    // ── 가입 토큰 ──

    @Test
    void 가입_토큰이_없거나_만료되거나_Access_토큰이면_401() throws Exception {
        expectProblem(signup(json(null, "남진", null, null, currentTerms())), 401, "UNAUTHORIZED");

        String token = signupToken("kakao-1");
        clock.advance(SignupTokens.LIFETIME.plus(Duration.ofSeconds(1)));
        expectProblem(signup(json(token, "남진", null, null, currentTerms())), 401, "UNAUTHORIZED");

        String access = testTokens.login(UserStatus.ACTIVE, ClientType.APP).accessToken();
        expectProblem(signup(json(access, "남진", null, null, currentTerms())), 401, "UNAUTHORIZED");
        assertThat(count("login_methods")).isZero();
    }

    @Test
    void 같은_가입_토큰으로_다시_오면_409_ALREADY_SIGNED_UP() throws Exception {
        String token = signupToken("kakao-1");
        signup(json(token, "남진", null, null, currentTerms())).andExpect(status().isCreated());

        expectProblem(signup(json(token, "다른이름", null, null, currentTerms())), 409, "ALREADY_SIGNED_UP");
        assertThat(count("users")).isEqualTo(1);
    }

    @Test
    void 웹_가입_쿠키가_다른_출처에서_오면_403() throws Exception {
        expectProblem(mockMvc.perform(post("/auth/signup")
                .cookie(new Cookie(AuthCookies.SIGNUP, signupToken("kakao-1")))
                .header(HttpHeaders.ORIGIN, "https://evil.test")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(null, "남진", null, null, currentTerms()))), 403, "ORIGIN_NOT_ALLOWED");
        assertThat(count("users")).isZero();
    }

    @Test
    void 마감_알림은_켠_사람만_켜지고_약관_동의에는_섞이지_않는다() throws Exception {
        signup(json(signupToken("kakao-1"), "남진", null, null, currentTerms())).andExpect(status().isCreated());
        assertThat(count("notification_choices")).isZero();
        signup(json(signupToken("kakao-2"), "영진", null, null, currentTerms()).replaceFirst("}$", ",\"deadlineAlert\":true}"))
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("""
                SELECT u.nickname || ' ' || c.category || ' ' || c.enabled || ' ' || (c.agreed_at IS NOT NULL)
                FROM notification_choices c JOIN users u ON u.id = c.user_id""", String.class))
                .isEqualTo("영진 SCRAP_DEADLINE true true");
        assertThat(count("terms_agreements")).isEqualTo(6);
    }

    @Test
    void 닉네임_미리_보기는_가입_토큰이_있어야_하고_1분에_30번까지() throws Exception {
        signup(json(signupToken("kakao-1"), "Baggy", null, null, currentTerms())).andExpect(status().isCreated());
        String token = signupToken("kakao-2");
        nicknameCheck(token, "baggy").andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false));
        nicknameCheck(token, "새이름").andExpect(jsonPath("$.available").value(true));
        expectProblem(nicknameCheck(token, "운영자"), 400, "VALIDATION_FAILED");
        expectProblem(nicknameCheck(token + "x", "새이름"), 401, "UNAUTHORIZED");
        for (int i = 0; i < 28; i++) {
            nicknameCheck(token, "새이름").andExpect(status().isOk());
        }
        expectProblem(nicknameCheck(token, "새이름"), 429, "TOO_MANY_REQUESTS");
        nicknameCheck(signupToken("kakao-3"), "새이름").andExpect(status().isOk());
        // 웹은 쿠키로
        mockMvc.perform(post("/auth/signup/nickname-check").contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("scene_signup", signupToken("kakao-4"))).header(HttpHeaders.ORIGIN, WEB)
                        .content("{\"nickname\":\"새이름\"}"))
                .andExpect(status().isOk());
    }

    private ResultActions nicknameCheck(String token, String nickname) throws Exception {
        return mockMvc.perform(post("/auth/signup/nickname-check").contentType(MediaType.APPLICATION_JSON)
                .content("{\"signupToken\":\"" + token + "\",\"nickname\":\"" + nickname + "\"}"));
    }

    // ── 도우미 ──

    private String signupToken(String providerUserId) {
        return signupTokens.issue(LoginProvider.KAKAO, providerUserId).token();
    }

    private ResultActions signup(String json) throws Exception {
        MockHttpServletRequestBuilder request = post("/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json);
        return mockMvc.perform(request);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    static String currentTerms() {
        return Arrays.stream(Terms.values())
                .map(t -> "{\"type\":\"" + t.name() + "\",\"version\":\"" + t.version() + "\"}")
                .collect(Collectors.joining(",", "[", "]"));
    }

    static String json(@Nullable String token, String nickname, @Nullable String realName, @Nullable String bio,
            String agreements) {
        return "{" + (token == null ? "" : "\"signupToken\":\"" + token + "\",")
                + "\"agreements\":" + agreements
                + ",\"nickname\":\"" + nickname + "\""
                + (realName == null ? "" : ",\"realName\":\"" + realName + "\"")
                + (bio == null ? "" : ",\"bio\":\"" + bio + "\"")
                + "}";
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
    }
}
