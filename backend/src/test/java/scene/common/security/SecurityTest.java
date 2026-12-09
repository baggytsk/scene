package scene.common.security;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import scene.TestcontainersConfiguration;
import scene.common.web.RequestIdFilter;
import scene.support.TestSecurityConfiguration;
import scene.support.TestUsers;
import scene.support.TruncateTables;
import scene.support.WithSceneUser;
import scene.user.UserStatus;

/**
 * Security 골격: 토큰 → 회원 상태 → 경로 규칙 · 메서드 검사 · Origin · CORS와 401 · 403 모양.
 * /test/** 는 같은 필터에 테스트용 규칙을 단 체인이고, 나머지 경로는 본 규칙(SecurityRules)을 탄다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class, SecurityTest.TestController.class})
@TestPropertySource(properties = "scene.web.allowed-origins=" + SecurityTest.WEB)
@TruncateTables
class SecurityTest {

    static final String WEB = "https://app.scene.test";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    @MockitoSpyBean
    MemberStatusReader memberStatusReader;

    // ── 토큰 ──

    @Test
    void 공개_경로는_토큰_없이_통과() throws Exception {
        mockMvc.perform(get("/test/public/ok")).andExpect(status().isOk());
    }

    @Test
    void 로그인_경로에_토큰이_없으면_401_UNAUTHORIZED() throws Exception {
        expectProblem(mockMvc.perform(get("/test/active/ok")), 401, "UNAUTHORIZED");
    }

    @Test
    void 만료_토큰은_공개_경로에서도_401_TOKEN_EXPIRED() throws Exception {
        expectProblem(mockMvc.perform(get("/test/public/ok").header(HttpHeaders.AUTHORIZATION, bearer("expired"))),
                401, "TOKEN_EXPIRED");
    }

    @Test
    void 위조_토큰은_401_UNAUTHORIZED() throws Exception {
        expectProblem(mockMvc.perform(get("/test/public/ok").header(HttpHeaders.AUTHORIZATION, bearer("forged"))),
                401, "UNAUTHORIZED");
    }

    @Test
    void 인증_방식_이름은_대소문자를_가리지_않는다() throws Exception {
        TestUsers.TestLogin member = user(UserStatus.ACTIVE);

        mockMvc.perform(get("/test/active/ok")
                        .header(HttpHeaders.AUTHORIZATION, "bearer " + TestSecurityConfiguration.validTokenFor(member)))
                .andExpect(status().isOk());
    }

    @Test
    void Bearer가_아닌_인증_헤더는_401_UNAUTHORIZED() throws Exception {
        expectProblem(mockMvc.perform(get("/test/public/ok").header(HttpHeaders.AUTHORIZATION, "Basic YTpi")),
                401, "UNAUTHORIZED");
    }

    @Test
    void 유효_토큰의_활동_회원은_통과하고_상태_조회는_요청당_한_번() throws Exception {
        TestUsers.TestLogin member = user(UserStatus.ACTIVE);

        mockMvc.perform(get("/test/active/ok").header(HttpHeaders.AUTHORIZATION, bearerFor(member)))
                .andExpect(status().isOk());

        verify(memberStatusReader, times(1)).read(any(), any());
    }

    @Test
    void 쿠키_토큰도_읽는다() throws Exception {
        TestUsers.TestLogin member = user(UserStatus.ACTIVE);

        mockMvc.perform(get("/test/active/ok").cookie(accessCookie(member))).andExpect(status().isOk());
    }

    @Test
    void 헤더가_있으면_쿠키는_보지_않는다() throws Exception {
        TestUsers.TestLogin member = user(UserStatus.ACTIVE);

        expectProblem(mockMvc.perform(get("/test/active/ok")
                        .header(HttpHeaders.AUTHORIZATION, bearer("forged")).cookie(accessCookie(member))),
                401, "UNAUTHORIZED");
    }

    @Test
    void 유효_토큰이어도_탈퇴_완료나_없는_회원이면_401_UNAUTHORIZED() throws Exception {
        expectProblem(mockMvc.perform(get("/test/public/ok")
                .header(HttpHeaders.AUTHORIZATION, bearerFor(user(UserStatus.WITHDRAWN)))), 401, "UNAUTHORIZED");
        expectProblem(mockMvc.perform(get("/test/public/ok")
                .header(HttpHeaders.AUTHORIZATION, bearerFor(new TestUsers.TestLogin(UUID.randomUUID(), UUID.randomUUID())))),
                401, "UNAUTHORIZED");
    }

    @Test
    void refresh_경로는_만료된_Access를_읽지_않는다() throws Exception {
        // Access를 읽었다면 TOKEN_EXPIRED. Refresh 토큰이 없어서 컨트롤러가 UNAUTHORIZED를 낸 것이면 건너뛴 것이다
        expectProblem(mockMvc.perform(post("/auth/refresh").cookie(new Cookie(AuthCookies.ACCESS, "expired"))
                .header(HttpHeaders.ORIGIN, WEB)), 401, "UNAUTHORIZED");
    }

    // ── 회원 상태 · 경로 규칙 ──

    @Test
    @WithSceneUser(status = UserStatus.SUSPENDED)
    void 정지_회원은_일반_경로에서_403_ACCOUNT_SUSPENDED() throws Exception {
        expectProblem(mockMvc.perform(get("/test/active/ok")), 403, "ACCOUNT_SUSPENDED");
    }

    @Test
    @WithSceneUser(status = UserStatus.SUSPENDED)
    void 정지_회원도_본인_경로는_통과() throws Exception {
        mockMvc.perform(get("/test/self/ok")).andExpect(status().isOk());
    }

    @Test
    @WithSceneUser(status = UserStatus.SUSPENDED)
    void 정지_회원이_규칙에_없는_경로면_403_ACCOUNT_SUSPENDED() throws Exception {
        expectProblem(mockMvc.perform(get("/test/nowhere")), 403, "ACCOUNT_SUSPENDED");
    }

    @Test
    @WithSceneUser(status = UserStatus.WITHDRAWAL_PENDING)
    void 탈퇴_대기는_일반_경로에서_403_WITHDRAWAL_PENDING이고_본인_경로만_통과() throws Exception {
        expectProblem(mockMvc.perform(get("/test/active/ok")), 403, "WITHDRAWAL_PENDING");
        mockMvc.perform(get("/test/self/ok")).andExpect(status().isOk());
    }

    @Test
    void 규칙에_없는_경로는_비로그인_401() throws Exception {
        expectProblem(mockMvc.perform(get("/test/nowhere")), 401, "UNAUTHORIZED");
    }

    @Test
    @WithSceneUser
    void 규칙에_없는_경로는_로그인하면_403_FORBIDDEN() throws Exception {
        expectProblem(mockMvc.perform(get("/test/nowhere")), 403, "FORBIDDEN");
    }

    // ── 본 규칙 (SecurityRules) ──

    @Test
    void 본_규칙에_없는_경로는_비로그인_401() throws Exception {
        expectProblem(mockMvc.perform(get("/clubs")), 401, "UNAUTHORIZED");
    }

    @Test
    @WithSceneUser
    void 본_규칙에_없는_경로는_로그인하면_403_FORBIDDEN() throws Exception {
        expectProblem(mockMvc.perform(get("/clubs")), 403, "FORBIDDEN");
    }

    @Test
    @WithSceneUser(status = UserStatus.SUSPENDED)
    void 정지_회원도_내_정보_보기는_규칙을_통과한다() throws Exception {
        // 컨트롤러는 로그인 API에서 생긴다. 404면 규칙은 통과한 것이다
        mockMvc.perform(get("/me")).andExpect(status().isNotFound());
    }

    @Test
    @WithSceneUser(status = UserStatus.WITHDRAWAL_PENDING)
    void 탈퇴_대기는_복구_경로를_통과한다() throws Exception {
        mockMvc.perform(delete("/me/withdrawal")).andExpect(status().isNotFound());
    }

    @Test
    @WithSceneUser(status = UserStatus.SUSPENDED)
    void 정지_회원은_복구_경로에서_403_ACCOUNT_SUSPENDED() throws Exception {
        expectProblem(mockMvc.perform(delete("/me/withdrawal")), 403, "ACCOUNT_SUSPENDED");
    }

    // ── 메서드 검사 ──

    @Test
    @WithSceneUser
    void 메서드_검사_거부는_403_FORBIDDEN() throws Exception {
        expectProblem(mockMvc.perform(get("/test/methods/denied")), 403, "FORBIDDEN");
    }

    @Test
    void 비로그인이_메서드_검사에_걸리면_401() throws Exception {
        expectProblem(mockMvc.perform(get("/test/methods/active-only")), 401, "UNAUTHORIZED");
    }

    @Test
    @WithSceneUser(status = UserStatus.SUSPENDED)
    void 정지_회원이_메서드_검사에_걸리면_403_ACCOUNT_SUSPENDED() throws Exception {
        expectProblem(mockMvc.perform(get("/test/methods/active-only")), 403, "ACCOUNT_SUSPENDED");
    }

    @Test
    @WithSceneUser
    void 메서드_검사를_통과하면_200() throws Exception {
        mockMvc.perform(get("/test/methods/active-only")).andExpect(status().isOk());
    }

    // ── Origin (CSRF) ──

    @Test
    void 인증_쿠키_POST가_다른_Origin이면_403_ORIGIN_NOT_ALLOWED() throws Exception {
        TestUsers.TestLogin member = user(UserStatus.ACTIVE);

        expectProblem(mockMvc.perform(post("/test/active/ok").cookie(accessCookie(member))
                .header(HttpHeaders.ORIGIN, "https://evil.example")), 403, "ORIGIN_NOT_ALLOWED");
    }

    @Test
    void 인증_쿠키_POST에_Origin이_없으면_403_ORIGIN_NOT_ALLOWED() throws Exception {
        TestUsers.TestLogin member = user(UserStatus.ACTIVE);

        expectProblem(mockMvc.perform(post("/test/active/ok").cookie(accessCookie(member))),
                403, "ORIGIN_NOT_ALLOWED");
    }

    @Test
    void Refresh_쿠키만_있어도_Origin을_본다() throws Exception {
        expectProblem(mockMvc.perform(post("/auth/refresh").cookie(new Cookie(AuthCookies.REFRESH, "r"))
                .header(HttpHeaders.ORIGIN, "https://evil.example")), 403, "ORIGIN_NOT_ALLOWED");
    }

    @Test
    void 인증_쿠키_POST가_허용_Origin이면_통과() throws Exception {
        TestUsers.TestLogin member = user(UserStatus.ACTIVE);

        mockMvc.perform(post("/test/active/ok").cookie(accessCookie(member)).header(HttpHeaders.ORIGIN, WEB))
                .andExpect(status().isOk());
    }

    @Test
    void 헤더_토큰_POST는_Origin이_없어도_통과() throws Exception {
        TestUsers.TestLogin member = user(UserStatus.ACTIVE);

        mockMvc.perform(post("/test/active/ok").header(HttpHeaders.AUTHORIZATION, bearerFor(member)))
                .andExpect(status().isOk());
    }

    // ── CORS ──

    @Test
    void CORS는_허용_출처만_자격_증명과_요청_ID_헤더를_연다() throws Exception {
        mockMvc.perform(options("/test/public/ok").header(HttpHeaders.ORIGIN, WEB)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, WEB))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
        mockMvc.perform(get("/test/public/ok").header(HttpHeaders.ORIGIN, WEB))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
                        containsString(RequestIdFilter.HEADER)));
    }

    @Test
    void CORS는_다른_출처를_거부한다() throws Exception {
        mockMvc.perform(options("/test/public/ok").header(HttpHeaders.ORIGIN, "https://evil.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    @Test
    void 필터가_쓴_401에도_CORS_헤더가_붙는다() throws Exception {
        mockMvc.perform(get("/test/active/ok").header(HttpHeaders.ORIGIN, WEB))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, WEB));
    }

    // ── 도우미 ──

    private TestUsers.TestLogin user(UserStatus status) {
        return TestUsers.login(jdbc, tx, status);
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private static String bearerFor(TestUsers.TestLogin member) {
        return bearer(TestSecurityConfiguration.validTokenFor(member));
    }

    private static Cookie accessCookie(TestUsers.TestLogin member) {
        return new Cookie(AuthCookies.ACCESS, TestSecurityConfiguration.validTokenFor(member));
    }

    /** problem+json · status · 최상위 code · requestId(본문 = 헤더) */
    private static void expectProblem(ResultActions result, int status, String code) throws Exception {
        String headerId = result.andReturn().getResponse().getHeader(RequestIdFilter.HEADER);
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.requestId").value(headerId))
                .andExpect(jsonPath("$.properties").doesNotExist());
    }

    @RestController
    static class TestController {

        @GetMapping({"/test/public/ok", "/test/active/ok", "/test/self/ok"})
        String ok() {
            return "ok";
        }

        @PostMapping("/test/active/ok")
        String post() {
            return "ok";
        }

        @GetMapping("/test/methods/denied")
        @PreAuthorize("denyAll()")
        String denied() {
            return "never";
        }

        @GetMapping("/test/methods/active-only")
        @PreAuthorize("hasAuthority('" + SceneAuthorities.ACTIVE + "')")
        String activeOnly() {
            return "ok";
        }
    }
}
