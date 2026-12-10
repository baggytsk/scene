package scene.common.error;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.RestController;
import scene.TestcontainersConfiguration;
import scene.common.web.RequestIdFilter;
import scene.support.TestSecurityConfiguration;

/**
 * 컨트롤러까지 온 에러가 모두 RFC 9457 + code + requestId로 나오는지 (테스트 전용 컨트롤러로 확인).
 * requestId는 매번 본문과 응답 헤더가 같은지까지 본다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class, ErrorResponseTest.TestController.class})
class ErrorResponseTest {

    private static final String UUID_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    @Autowired
    MockMvc mockMvc;

    @Test
    void 기능이_던진_예외는_ErrorCode의_상태와_code로() throws Exception {
        expectProblem(mockMvc.perform(get("/test/errors/scene/NICKNAME_TAKEN")), 409, "NICKNAME_TAKEN")
                .andExpect(jsonPath("$.detail").value(ErrorCode.NICKNAME_TAKEN.message()));
    }

    @Test
    void 예상_못_한_예외는_500_고정_문구이고_원래_메시지를_싣지_않는다() throws Exception {
        expectProblem(mockMvc.perform(get("/test/errors/boom")), 500, "INTERNAL_ERROR")
                .andExpect(jsonPath("$.detail").value(ErrorCode.INTERNAL_ERROR.message()))
                .andExpect(content().string(not(containsString("secret"))))
                .andExpect(content().string(not(containsString("IllegalStateException"))))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test
    void 깨진_JSON은_400_MALFORMED_REQUEST이고_파서_메시지를_싣지_않는다() throws Exception {
        expectProblem(mockMvc.perform(post("/test/errors/body")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\": ")),
                400, "MALFORMED_REQUEST")
                .andExpect(jsonPath("$.detail").value(ErrorCode.MALFORMED_REQUEST.message()));
    }

    @Test
    void 본문_검증_실패는_400_VALIDATION_FAILED와_필드별_이유() throws Exception {
        expectProblem(mockMvc.perform(post("/test/errors/body")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\": \" \"}")),
                400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.errors[0].reason").isNotEmpty());
    }

    @Test
    void 쿼리_값_검증_실패도_400_VALIDATION_FAILED() throws Exception {
        expectProblem(mockMvc.perform(get("/test/errors/param").param("size", "0")), 400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[0].field").value("size"));
    }

    @Test
    void 지원하지_않는_메서드는_405_METHOD_NOT_ALLOWED() throws Exception {
        expectProblem(mockMvc.perform(get("/test/errors/body")), 405, "METHOD_NOT_ALLOWED");
    }

    @Test
    void 지원하지_않는_본문_형식은_415_UNSUPPORTED_MEDIA_TYPE() throws Exception {
        expectProblem(mockMvc.perform(post("/test/errors/body")
                        .contentType(MediaType.TEXT_PLAIN).content("name")),
                415, "UNSUPPORTED_MEDIA_TYPE");
    }

    @Test
    void 없는_경로는_404_NOT_FOUND() throws Exception {
        expectProblem(mockMvc.perform(get("/test/errors/no-such-path")), 404, "NOT_FOUND");
    }

    @Test
    void 동시_요청으로_유일_제약이_터지면_표의_code로() throws Exception {
        String nickname = "n" + UUID.randomUUID().toString().substring(0, 8);
        expectProblem(mockMvc.perform(post("/test/errors/duplicate-nickname").param("nickname", nickname)),
                409, "NICKNAME_TAKEN");
    }

    @Test
    void 표에_없는_제약이_터지면_500이고_제약_이름을_싣지_않는다() throws Exception {
        expectProblem(mockMvc.perform(post("/test/errors/too-long-nickname")), 500, "INTERNAL_ERROR")
                .andExpect(content().string(not(containsString("users_nickname_length_check"))));
    }

    @Test
    void 커밋_때_터지는_지연_외래_키_위반도_전역_처리기가_잡는다() throws Exception {
        expectProblem(mockMvc.perform(post("/test/errors/club-without-owner")), 500, "INTERNAL_ERROR")
                .andExpect(content().string(not(containsString("clubs_owner_membership_fkey"))));
    }

    @Test
    void 요청_ID는_서버가_만들고_들어온_값은_쓰지_않는다() throws Exception {
        mockMvc.perform(get("/test/errors/ok").header(RequestIdFilter.HEADER, "evil\nforged-id"))
                .andExpect(status().isOk())
                .andExpect(header().string(RequestIdFilter.HEADER, matchesPattern(UUID_PATTERN)));
    }

    /** problem+json · status · code · requestId(본문 = 헤더) */
    private static ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        String headerId = result.andReturn().getResponse().getHeader(RequestIdFilter.HEADER);
        return result
                .andExpect(status().is(status))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(header().string(RequestIdFilter.HEADER, matchesPattern(UUID_PATTERN)))
                .andExpect(jsonPath("$.requestId").value(headerId))
                .andExpect(jsonPath("$.properties").doesNotExist());
    }

    record Body(@NotBlank String name) {
    }

    @RestController
    @RequestMapping("/test/errors")
    static class TestController {

        private final JdbcTemplate jdbc;
        private final TransactionTemplate tx;

        TestController(JdbcTemplate jdbc, TransactionTemplate tx) {
            this.jdbc = jdbc;
            this.tx = tx;
        }

        @GetMapping("/ok")
        String ok() {
            return "ok";
        }

        @GetMapping("/scene/{code}")
        void scene(@PathVariable ErrorCode code) {
            throw new SceneException(code);
        }

        @GetMapping("/boom")
        void boom() {
            throw new IllegalStateException("SELECT secret FROM users");
        }

        @PostMapping("/body")
        Body body(@Valid @RequestBody Body body) {
            return body;
        }

        @GetMapping("/param")
        int param(@RequestParam @Min(1) int size) {
            return size;
        }

        /** 서비스의 중복 조회를 동시에 통과한 두 요청이 차례로 INSERT한 상황 */
        @PostMapping("/duplicate-nickname")
        void duplicateNickname(@RequestParam String nickname) {
            jdbc.update("INSERT INTO users (status, nickname) VALUES ('ACTIVE', ?)", nickname);
            jdbc.update("INSERT INTO users (status, nickname) VALUES ('ACTIVE', ?)", nickname.toUpperCase());
        }

        /** 소유자 멤버십 없이 동아리만 만든 서비스 버그. 소유자 외래 키는 지연 검사라 INSERT는 통과하고 커밋 때 터진다 */
        @PostMapping("/club-without-owner")
        void clubWithoutOwner() {
            tx.executeWithoutResult(s -> {
                Long userId = jdbc.queryForObject(
                        "INSERT INTO users (status, nickname) VALUES ('ACTIVE', ?) RETURNING id", Long.class,
                        "c" + UUID.randomUUID().toString().substring(0, 8));
                jdbc.update("""
                        INSERT INTO clubs (type, name, region, owner_user_id, owner_status)
                        VALUES ('CREW', '소유자 없는 크루', 'SEOUL', ?, 'ACTIVE')""", userId);
            });
        }

        /** 입력 검증이 막았어야 할 값이 DB까지 간 상황 (버그) */
        @PostMapping("/too-long-nickname")
        void tooLongNickname() {
            jdbc.update("INSERT INTO users (status, nickname) VALUES ('ACTIVE', ?)", "열세글자가넘는아주긴닉네임");
        }
    }
}
