package scene.club;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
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
import scene.user.WithdrawalCompleted;
import scene.user.WithdrawalRequested;

/** 가입 질문 · 답 · 거절 사유 전달 · 지난 부원 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class, TestTokens.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class JoinQuestionApiTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TestTokens testTokens;

    @Autowired
    MutableClock clock;

    @Autowired
    ApplicationExpiryJob expiry;

    @Autowired
    ApplicationEventPublisher events;

    @Autowired
    ClubReports reports;

    @Autowired
    TransactionTemplate tx;

    private TestTokens.Login owner;
    private String club;

    @BeforeEach
    void setUp() throws Exception {
        owner = login();
        String location = send(post("/clubs"), owner, Map.of("type", "CREW", "name", "크루", "region", "SEOUL",
                "recruiting", true)).andExpect(status().isCreated()).andReturn().getResponse()
                .getHeader(HttpHeaders.LOCATION);
        club = location.substring("/clubs/".length());
    }

    // ── 질문 ──

    @Test
    void 질문은_승인_필요_동아리의_신청자와_권한자만_읽고_그대로인_질문만_번호를_지킨다() throws Exception {
        List<String> ids = questions(choice(true), text(false));
        TestTokens.Login visitor = login();
        mockMvc.perform(get(path("/join-questions"))).andExpect(status().isUnauthorized());
        send(get(path("/join-questions")), visitor, null).andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].options[1]").value("락킹"));
        send(put(path("/join-questions")), visitor, Map.of("questions", List.of())).andExpect(status().isForbidden());

        // 필수만 바꾸면 같은 번호, 글을 바꾸면 새 번호
        Map<String, Object> same = with(choice(false), "questionId", ids.get(0));
        Map<String, Object> edited = with(text(false), "questionId", ids.get(1));
        edited.put("label", "춤춘 지 얼마나 됐나요");
        List<String> after = questions(same, edited);
        assertThat(after.get(0)).isEqualTo(ids.get(0));
        assertThat(after.get(1)).isNotEqualTo(ids.get(1));

        jdbc.update("UPDATE clubs SET recruiting = false");
        send(get(path("/join-questions")), visitor, null).andExpect(jsonPath("$.items.length()").value(0));
        jdbc.update("UPDATE clubs SET recruiting = true, join_policy = 'AUTO'");
        send(get(path("/join-questions")), visitor, null).andExpect(jsonPath("$.items.length()").value(0));
        send(get(path("/join-questions")), owner, null).andExpect(jsonPath("$.items.length()").value(2));
    }

    @Test
    void 질문은_다섯_개_예순_자_보기는_서로_다른_둘에서_열_개() throws Exception {
        questions(numbered(1), numbered(2), numbered(3), numbered(4), numbered(5));
        invalidQuestions(numbered(1), numbered(2), numbered(3), numbered(4), numbered(5), numbered(6));
        // 답은 질문 글로만 구분된다
        invalidQuestions(text(false), with(choice(false), "label", " 경력 "));
        invalidQuestions(with(text(false), "label", "가".repeat(61)));
        invalidQuestions(with(text(false), "label", "씨발"));
        invalidQuestions(with(choice(false), "options", List.of("하나")));
        invalidQuestions(with(choice(false), "options", List.of("하나", " 하나 ")));
        invalidQuestions(with(choice(false), "options", List.of("하나", "가".repeat(31))));
        invalidQuestions(with(choice(false), "options", List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11")));
    }

    // ── 답 ──

    @Test
    void 답은_운영진과_본인만_보고_질문을_고쳐도_그때_글로_남는다() throws Exception {
        List<String> ids = questions(choice(true), text(false));
        TestTokens.Login applicant = login();
        apply(applicant, Map.of(ids.get(0), "락킹", ids.get(1), "  3년 ")).andExpect(status().isCreated());
        questions(text(false));

        for (String field : List.of("items[0]", "application")) {
            TestTokens.Login viewer = field.equals("application") ? applicant : owner;
            send(get(path("/applications" + (field.equals("application") ? "/me" : ""))), viewer, null)
                    .andExpect(jsonPath("$." + field + ".answers.length()").value(2))
                    .andExpect(jsonPath("$." + field + ".answers[0].label").value("주로 추는 장르"))
                    .andExpect(jsonPath("$." + field + ".answers[1].answer").value("3년"));
        }
        send(get(path("/applications")), owner, null)
                .andExpect(jsonPath("$.items[0].withoutAnswers").doesNotExist());
        send(get(path("/applications/me")), login(), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.application").doesNotExist());
        send(get(path("/applications")), applicant, null).andExpect(status().isForbidden());
        assertThat(membership(applicant)).containsEntry("consent_version", MembershipService.CONSENT_VERSION);
    }

    @Test
    void 필수가_비었거나_없는_질문이면_409_보기_밖이나_긴_답은_400() throws Exception {
        List<String> ids = questions(choice(true), text(false));
        TestTokens.Login applicant = login();
        for (Map<String, Object> changed : List.of(Map.<String, Object>of(), Map.<String, Object>of(ids.get(0), "  "),
                Map.<String, Object>of(ids.get(0), "락킹", UUID.randomUUID().toString(), "답"))) {
            apply(applicant, changed).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("JOIN_QUESTIONS_CHANGED"));
        }
        apply(applicant, Map.of(ids.get(0), "비보잉")).andExpect(status().isBadRequest());
        apply(applicant, Map.of(ids.get(0), "락킹", ids.get(1), "가".repeat(201))).andExpect(status().isBadRequest());
        apply(applicant, Map.of(ids.get(0), "락킹", ids.get(1), "a\u0000b")).andExpect(status().isBadRequest());
        String twice = "{\"agreed\":true,\"answers\":{\"%s\":\"락킹\",\"%s\":\"왁킹\"}}"
                .formatted(ids.get(0), ids.get(0).toUpperCase());
        raw(post(path("/applications")), applicant, twice).andExpect(status().isBadRequest());
        raw(post(path("/applications")), applicant, "{\"agreed\":true,\"answers\":{\"x\":\"락킹\"}}")
                .andExpect(status().isBadRequest());
        apply(applicant, Map.of(ids.get(0), "락킹", ids.get(1), "가".repeat(200))).andExpect(status().isCreated());
    }

    @Test
    void 옛_앱과_바로_가입은_답_없이_받고_까닭을_보인다() throws Exception {
        TestTokens.Login before = login();
        apply(before, null).andExpect(status().isCreated());
        questions(choice(true));
        TestTokens.Login old = login();
        apply(old, null).andExpect(status().isCreated());
        assertThat(membership(old)).containsEntry("consent_version", MembershipService.OLD_CONSENT_VERSION);

        jdbc.update("UPDATE clubs SET join_policy = 'AUTO'");
        TestTokens.Login member = login();
        apply(member, Map.of()).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("ACTIVE"));
        assertThat(membership(member)).containsEntry("apply_answers", null);
        send(delete(path("/members/" + member.userPublicId())), owner, null).andExpect(status().isNoContent());
        apply(member, Map.of()).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"));

        send(get(path("/applications")), owner, null)
                .andExpect(jsonPath("$.items[0].withoutAnswers").doesNotExist())
                .andExpect(jsonPath("$.items[1].withoutAnswers").value("OLD_APP"))
                .andExpect(jsonPath("$.items[2].withoutAnswers").value("AUTO_JOIN"));
    }

    @Test
    void 승인_거절_취소_만료_탈퇴_신청이면_답을_지운다() throws Exception {
        String id = questions(text(false)).getFirst();
        TestTokens.Login approved = applied(id);
        TestTokens.Login rejected = applied(id);
        TestTokens.Login canceled = applied(id);
        TestTokens.Login leaving = applied(id);
        TestTokens.Login expired = applied(id);
        send(post(path("/applications/" + approved.userPublicId() + "/approve")), owner, null)
                .andExpect(status().isNoContent());
        reject(rejected, Map.of()).andExpect(status().isNoContent());
        send(delete(path("/applications/me")), canceled, null).andExpect(status().isNoContent());
        tx.executeWithoutResult(s -> events.publishEvent(new WithdrawalRequested(userId(leaving), clock.instant())));
        assertThat(membership(expired).get("apply_answers")).isNotNull();
        clock.advance(Duration.ofDays(31));
        expiry.expireAll();
        for (TestTokens.Login login : List.of(approved, rejected, canceled, leaving, expired)) {
            assertThat(membership(login)).containsEntry("apply_answers", null);
        }
    }

    @Test
    void 신고_사본에_질문이_들어가고_관리자가_지우면_질문도_비운다() throws Exception {
        questions(choice(false));
        long id = jdbc.queryForObject("SELECT id FROM clubs", Long.class);
        assertThat(reports.current(id, null).orElseThrow().text()).contains("주로 추는 장르", "락킹");
        tx.executeWithoutResult(s -> reports.remove(id, userId(owner), clock.instant()));
        send(get(path("/join-questions")), owner, null).andExpect(jsonPath("$.items.length()").value(0));
    }

    // ── 거절 사유 ──

    @Test
    void 거절_사유는_전달하기로_한_것만_90일_동안_보이고_다시_신청하면_사라진다() throws Exception {
        TestTokens.Login told = login();
        apply(told, Map.of()).andExpect(status().isCreated());
        reject(told, Map.of("reason", "씨발", "shareReason", true)).andExpect(status().isBadRequest());
        reject(told, Map.of("reason", "정원 초과", "shareReason", true)).andExpect(status().isNoContent());
        TestTokens.Login untold = login();
        apply(untold, null).andExpect(status().isCreated());
        reject(untold, Map.of("reason", "운영진만 볼 말")).andExpect(status().isNoContent());

        mine(told).andExpect(jsonPath("$.application.status").value("REJECTED"))
                .andExpect(jsonPath("$.application.rejectReason").value("정원 초과"));
        mine(untold).andExpect(jsonPath("$.application.status").value("REJECTED"))
                .andExpect(jsonPath("$.application.rejectReason").doesNotExist());
        rejected(told).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].clubId").value(club))
                .andExpect(jsonPath("$.items[0].rejectedAt").isString())
                .andExpect(jsonPath("$.items[0].rejectReason").value("정원 초과"));
        String hidden = rejected(untold).andExpect(jsonPath("$.items.length()").value(1))
                .andReturn().getResponse().getContentAsString();
        assertThat(hidden).doesNotContain("운영진만 볼 말", owner.userPublicId().toString());
        // 옛 앱이 읽는 목록에는 섞지 않는다
        send(get("/me/clubs"), told, null).andExpect(jsonPath("$.items.length()").value(0));

        apply(untold, Map.of()).andExpect(status().isCreated());
        mine(untold).andExpect(jsonPath("$.application.status").value("PENDING"));
        rejected(untold).andExpect(jsonPath("$.items.length()").value(0));
        send(delete(path("/applications/me")), untold, null).andExpect(status().isNoContent());
        mine(untold).andExpect(jsonPath("$.application").doesNotExist());

        jdbc.update("UPDATE membership_history SET created_at = ?::timestamptz - interval '91 days'",
                clock.instant().toString());
        mine(told).andExpect(jsonPath("$.application").doesNotExist());
        rejected(told).andExpect(jsonPath("$.items.length()").value(0));
    }

    // ── 지난 부원 ──

    @Test
    void 지난_부원은_활동하다_끝난_사람만_최근순이고_실명과_내보냄은_없다() throws Exception {
        TestTokens.Login left = member();
        TestTokens.Login kicked = member();
        TestTokens.Login back = member();
        TestTokens.Login onlyRejected = login();
        apply(onlyRejected, Map.of()).andExpect(status().isCreated());
        reject(onlyRejected, Map.of()).andExpect(status().isNoContent());
        for (TestTokens.Login login : List.of(left, back)) {
            send(delete(path("/members/me")), login, null).andExpect(status().isNoContent());
        }
        send(delete(path("/members/" + kicked.userPublicId())), owner, null).andExpect(status().isNoContent());
        apply(back, Map.of()).andExpect(status().isCreated());
        reject(back, Map.of()).andExpect(status().isNoContent());

        String body = send(get(path("/members/past")), owner, null)
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].userId").value(kicked.userPublicId().toString()))
                .andExpect(jsonPath("$.items[1].userId").value(back.userPublicId().toString()))
                .andExpect(jsonPath("$.items[2].roleName").value("멤버"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("홍길동", "KICKED");
        String cursor = JsonPath.read(send(get(path("/members/past?size=2")), owner, null)
                .andReturn().getResponse().getContentAsString(), "$.nextCursor");
        send(get(path("/members/past?size=2&cursor=" + cursor)), owner, null)
                .andExpect(jsonPath("$.items.length()").value(1));
        send(get(path("/members/past")), left, null).andExpect(status().isForbidden());

        // 다시 신청해 대기 중이면 신청 목록에만 나온다. 30일이 지난 신청은 대기로 보지 않는다
        apply(back, Map.of()).andExpect(status().isCreated());
        send(get(path("/members/past")), owner, null).andExpect(jsonPath("$.items.length()").value(2));
        Map<String, Object> applied = jdbc.queryForMap("SELECT applied_at FROM club_memberships WHERE user_id = ?", userId(back));
        jdbc.update("UPDATE club_memberships SET applied_at = applied_at - interval '31 days' WHERE user_id = ?", userId(back));
        send(get(path("/members/past")), owner, null).andExpect(jsonPath("$.items.length()").value(3));
        jdbc.update("UPDATE club_memberships SET applied_at = ? WHERE user_id = ?", applied.get("applied_at"), userId(back));

        // 다시 부원이 되거나 탈퇴가 끝나면 빠진다
        send(post(path("/applications/" + back.userPublicId() + "/approve")), owner, null)
                .andExpect(status().isNoContent());
        jdbc.update("UPDATE users SET status = 'WITHDRAWN', nickname = NULL, real_name = NULL WHERE id = ?", userId(left));
        tx.executeWithoutResult(s -> events.publishEvent(new WithdrawalCompleted(userId(left), false, clock.instant())));
        send(get(path("/members/past")), owner, null).andExpect(jsonPath("$.items.length()").value(1));
    }

    // ── 도우미 ──

    private static Map<String, Object> choice(boolean required) {
        return new HashMap<>(Map.of("label", "주로 추는 장르", "kind", "CHOICE", "options", List.of("왁킹", "락킹"),
                "required", required));
    }

    private static Map<String, Object> text(boolean required) {
        return new HashMap<>(Map.of("label", "경력", "kind", "SHORT", "required", required));
    }

    private static Map<String, Object> numbered(int n) {
        return with(text(false), "label", "질문 " + n);
    }

    private static Map<String, Object> with(Map<String, Object> question, String key, Object value) {
        question.put(key, value);
        return question;
    }

    @SafeVarargs
    private List<String> questions(Map<String, Object>... questions) throws Exception {
        String body = send(put(path("/join-questions")), owner, Map.of("questions", List.of(questions)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.items[*].questionId");
    }

    @SafeVarargs
    private void invalidQuestions(Map<String, Object>... questions) throws Exception {
        send(put(path("/join-questions")), owner, Map.of("questions", List.of(questions)))
                .andExpect(status().isBadRequest());
    }

    /** answers가 없으면 옛 앱 */
    private ResultActions apply(TestTokens.Login login, Map<String, Object> answers) throws Exception {
        return send(post(path("/applications")), login,
                answers == null ? Map.of("agreed", true) : Map.of("agreed", true, "answers", answers));
    }

    private TestTokens.Login applied(String question) throws Exception {
        TestTokens.Login login = login();
        apply(login, Map.of(question, "답")).andExpect(status().isCreated());
        return login;
    }

    private TestTokens.Login member() throws Exception {
        TestTokens.Login login = login();
        apply(login, Map.of()).andExpect(status().isCreated());
        send(post(path("/applications/" + login.userPublicId() + "/approve")), owner, null)
                .andExpect(status().isNoContent());
        return login;
    }

    private ResultActions reject(TestTokens.Login applicant, Map<String, Object> body) throws Exception {
        return send(post(path("/applications/" + applicant.userPublicId() + "/reject")), owner, body);
    }

    private ResultActions mine(TestTokens.Login login) throws Exception {
        return send(get(path("/applications/me")), login, null).andExpect(status().isOk());
    }

    private ResultActions rejected(TestTokens.Login login) throws Exception {
        return send(get("/me/club-applications/rejected"), login, null).andExpect(status().isOk());
    }

    private Map<String, Object> membership(TestTokens.Login login) {
        return jdbc.queryForMap("SELECT * FROM club_memberships WHERE user_id = ?", userId(login));
    }

    private String path(String rest) {
        return "/clubs/" + club + rest;
    }

    private ResultActions send(MockHttpServletRequestBuilder request, TestTokens.Login login, Map<String, Object> body)
            throws Exception {
        return raw(request, login, body == null ? null : ClubApiTest.json(body));
    }

    private ResultActions raw(MockHttpServletRequestBuilder request, TestTokens.Login login, String body)
            throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken()));
    }

    private TestTokens.Login login() {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        jdbc.update("UPDATE users SET real_name = '홍길동' WHERE public_id = ?", login.userPublicId());
        return login;
    }

    private long userId(TestTokens.Login login) {
        return jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, login.userPublicId());
    }
}
