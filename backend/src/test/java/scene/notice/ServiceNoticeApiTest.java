package scene.notice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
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
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 서비스 공지 읽기 · 쓰기 · 고치기 · 내리기 (FN-51 · FN-6) */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class ServiceNoticeApiTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    TestTokens testTokens;
    @Autowired
    MutableClock clock;

    private TestTokens.Login admin;
    private TestTokens.Login member;

    @BeforeEach
    void setUp() {
        admin = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        jdbc.update("INSERT INTO service_admins (user_id) VALUES (?)", id(admin));
        member = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
    }

    @Test
    void 로그인하지_않아도_정지된_회원도_읽는다() throws Exception {
        String first = publish("첫 공지", false);
        String second = publish("둘째 공지", true);
        TestTokens.Login suspended = testTokens.login(UserStatus.SUSPENDED, ClientType.APP);

        for (ResultActions list : List.of(mockMvc.perform(get("/notices")), as(suspended, get("/notices")))) {
            list.andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(2)))
                    .andExpect(jsonPath("$.items[0].noticeId").value(second))
                    .andExpect(jsonPath("$.items[0].important").value(true))
                    .andExpect(jsonPath("$.items[0].body").doesNotExist())
                    .andExpect(jsonPath("$.items[1].noticeId").value(first));
        }
        mockMvc.perform(get("/notices/" + first)).andExpect(status().isOk())
                .andExpect(jsonPath("$.body").value("본문이에요"));
        as(suspended, get("/notices/" + first)).andExpect(status().isOk());
    }

    @Test
    void 스무_개씩_이어_읽는다() throws Exception {
        for (int i = 0; i < 21; i++) {
            publish("공지 " + i, false);
        }
        String page = body(mockMvc.perform(get("/notices")).andExpect(jsonPath("$.items", hasSize(20))));
        mockMvc.perform(get("/notices").param("cursor", JsonPath.<String>read(page, "$.nextCursor")))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].title").value("공지 0"))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
    }

    @Test
    void 관리자가_아니면_쓰지도_고치지도_내리지도_못한다() throws Exception {
        String notice = publish("공지", false);

        as(member, write(post("/admin/notices"), "새 공지", true)).andExpect(status().isForbidden());
        as(member, write(put("/admin/notices/" + notice), "바꿈", null)).andExpect(status().isForbidden());
        as(member, delete("/admin/notices/" + notice)).andExpect(status().isForbidden());
        mockMvc.perform(write(post("/admin/notices"), "새 공지", true)).andExpect(status().isUnauthorized());
        assertThat(count("service_notices")).isEqualTo(1);
    }

    @Test
    void 중요_공지만_활동_회원_전원에게_알린다() throws Exception {
        jdbc.update("UPDATE users SET push_enabled = false WHERE id = ?", id(member));
        testTokens.login(UserStatus.SUSPENDED, ClientType.APP);
        testTokens.login(UserStatus.WITHDRAWAL_PENDING, ClientType.APP);

        publish("일반 공지", false);
        assertThat(count("notifications")).isZero();

        String notice = publish("이용약관이 1월 20일부터 바뀌어요", true);
        assertThat(jdbc.queryForList("SELECT user_id FROM notifications ORDER BY id", Long.class))
                .containsExactlyInAnyOrder(id(admin), id(member));
        as(member, get("/me/notifications")).andExpect(jsonPath("$.unreadCount").value(1))
                .andExpect(jsonPath("$.items[0].type").value("SERVICE_NOTICE"))
                .andExpect(jsonPath("$.items[0].body").value("공지: 이용약관이 1월 20일부터 바뀌어요"))
                .andExpect(jsonPath("$.items[0].target.kind").value("SERVICE_NOTICE"))
                .andExpect(jsonPath("$.items[0].target.noticeId").value(notice));
    }

    @Test
    void 일반_공지를_고치면_게시_시각은_그대로이고_이전_글이_남는다() throws Exception {
        String notice = publish("점검 안내", false);
        String publishedAt = JsonPath.read(body(mockMvc.perform(get("/notices/" + notice))), "$.publishedAt");
        clock.advance(Duration.ofMinutes(5));

        as(admin, write(put("/admin/notices/" + notice), "점검 안내", null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.editedAt").doesNotExist());
        assertThat(count("service_notice_revisions")).isZero();

        as(admin, write(put("/admin/notices/" + notice), "점검 시간 변경", null)).andExpect(status().isOk());
        mockMvc.perform(get("/notices/" + notice)).andExpect(jsonPath("$.title").value("점검 시간 변경"))
                .andExpect(jsonPath("$.publishedAt").value(publishedAt))
                .andExpect(jsonPath("$.editedAt").exists());
        assertThat(jdbc.queryForObject("SELECT title FROM service_notice_revisions", String.class)).isEqualTo("점검 안내");
    }

    @Test
    void 중요_공지는_고칠_수_없다() throws Exception {
        String notice = publish("약관 변경", true);

        as(admin, write(put("/admin/notices/" + notice), "약관 변경 (수정)", null)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SERVICE_NOTICE_LOCKED"));
        mockMvc.perform(get("/notices/" + notice)).andExpect(jsonPath("$.title").value("약관 변경"));
    }

    @Test
    void 내리면_보이지_않고_알림은_내린_공지로_바뀌며_기록은_남는다() throws Exception {
        String notice = publish("잘못 쓴 공지", true);

        as(admin, delete("/admin/notices/" + notice)).andExpect(status().isNoContent());

        mockMvc.perform(get("/notices")).andExpect(jsonPath("$.items", hasSize(0)));
        mockMvc.perform(get("/notices/" + notice)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SERVICE_NOTICE_NOT_FOUND"));
        as(admin, delete("/admin/notices/" + notice)).andExpect(status().isNotFound());
        as(member, get("/me/notifications")).andExpect(jsonPath("$.items[0].body").value("내린 공지예요"))
                .andExpect(jsonPath("$.items[0].target").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT removed_by_user_id FROM service_notices", Long.class)).isEqualTo(id(admin));
    }

    @Test
    void 같은_제목은_십_분_안에_다시_올리지_못하고_내렸으면_올린다() throws Exception {
        String notice = publish("점검 안내", true);

        as(admin, write(post("/admin/notices"), "점검 안내", true)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SERVICE_NOTICE_DUPLICATE"));
        assertThat(count("notifications")).isEqualTo(2);

        as(admin, delete("/admin/notices/" + notice)).andExpect(status().isNoContent());
        publish("점검 안내", true);
        clock.advance(Duration.ofMinutes(11));
        publish("점검 안내", true);
    }

    @Test
    void 빈_글과_쓸_수_없는_표현은_막는다() throws Exception {
        as(admin, write(post("/admin/notices"), "   ", true)).andExpect(status().isBadRequest());
        as(admin, write(post("/admin/notices"), "씨발", true)).andExpect(status().isBadRequest());
        as(admin, write(post("/admin/notices"), "중요 여부 없음", null)).andExpect(status().isBadRequest());
        assertThat(count("service_notices")).isZero();
    }

    private String publish(String title, boolean important) throws Exception {
        return JsonPath.read(body(as(admin, write(post("/admin/notices"), title, important))
                .andExpect(status().isCreated())), "$.noticeId");
    }

    private static MockHttpServletRequestBuilder write(MockHttpServletRequestBuilder request, String title, Boolean important) {
        return request.contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"" + title + "\",\"body\":\"본문이에요\""
                + (important == null ? "" : ",\"important\":" + important) + "}");
    }

    private ResultActions as(TestTokens.Login who, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + who.accessToken()));
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    private long id(TestTokens.Login login) {
        return jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, login.userPublicId());
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
