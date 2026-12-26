package scene.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.hamcrest.Matchers;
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
import scene.common.time.SceneTime;
import scene.photo.InMemoryPhotoStorage;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 행사 신청 양식 · 신청 · 본인 취소 · 내가 신청한 행사 (FN-10 · FN-49, docs/dev/event-apply.md) */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class,
        InMemoryPhotoStorage.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class EventApplicationApiTest {

    static final LocalDate TODAY = SceneTime.date(MutableClock.BASE);

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TestTokens testTokens;

    @Autowired
    MutableClock clock;

    // ── 양식 ──

    @Test
    void 양식을_저장하면_판이_오르고_회원은_남은_자리와_유료일_때만_계좌를_본다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login fan = login();
        String eventId = publish(admin, event(true));
        // 양식 전: 빈 양식 · 상세는 준비 중
        authed(get("/events/" + eventId + "/application-form"), fan).andExpect(status().isOk())
                .andExpect(jsonPath("$.tickets").isEmpty())
                .andExpect(jsonPath("$.consentVersion").value("2026-12"))
                .andExpect(jsonPath("$.manage").doesNotExist());
        authed(get("/events/" + eventId), fan).andExpect(jsonPath("$.apply.state").value("PREPARING"));

        int version = version(admin, eventId);
        Map<String, Object> form = form(List.of(ticket(null, "일반", 0, 2), ticket(null, "후원", 10000, null)),
                List.of(choice(null, "포지션", true, "댄서", "관객"), shortQ(null, "하고 싶은 말", false)), true);
        saveForm(admin, eventId, version, form).andExpect(status().isOk())
                .andExpect(jsonPath("$.manage.version").value(version + 1))
                .andExpect(jsonPath("$.manage.hasApplicants").value(false))
                .andExpect(jsonPath("$.tickets[0].appliedCount").value(0))
                .andExpect(jsonPath("$.questions[0].questionId").isNotEmpty());
        expectProblem(saveForm(admin, eventId, version, form), 409, "EVENT_STALE");

        authed(get("/events/" + eventId + "/application-form"), fan).andExpect(status().isOk())
                .andExpect(jsonPath("$.tickets[*].name").value(Matchers.contains("일반", "후원")))
                .andExpect(jsonPath("$.tickets[0].capacity").isEmpty())
                .andExpect(jsonPath("$.tickets[0].remaining").isEmpty())
                .andExpect(jsonPath("$.tickets[0].appliedCount").isEmpty())
                .andExpect(jsonPath("$.tickets[0].full").value(false))
                .andExpect(jsonPath("$.bankAccount.bankName").value("한빛은행"))
                .andExpect(jsonPath("$.questions[0].options").value(Matchers.contains("댄서", "관객")))
                .andExpect(jsonPath("$.manage").doesNotExist());
        authed(get("/events/" + eventId), fan)
                .andExpect(jsonPath("$.apply.state").value("OPEN"))
                .andExpect(jsonPath("$.apply.closesAt").value(at(1, 19)))
                .andExpect(jsonPath("$.apply.tickets[0].capacity").isEmpty())
                .andExpect(jsonPath("$.apply.tickets[0].remaining").isEmpty())
                .andExpect(jsonPath("$.apply.mine").doesNotExist());
        // 정원과 남은 자리는 행사를 관리하는 사람만 본다
        mockMvc.perform(get("/events/" + eventId)).andExpect(jsonPath("$.apply.tickets[0].capacity").isEmpty())
                .andExpect(jsonPath("$.apply.tickets[0].remaining").isEmpty());
        authed(get("/events/" + eventId), admin).andExpect(jsonPath("$.apply.tickets[0].capacity").value(2))
                .andExpect(jsonPath("$.apply.tickets[0].remaining").value(2));

        // 무료 종류만 남기면 회원에게 계좌가 나가지 않는다 (관리자는 본다)
        String free = ticketId(admin, eventId, 0);
        saveForm(admin, eventId, version + 1, form(List.of(ticket(free, "일반", 0, 2)), List.of(), true))
                .andExpect(status().isOk());
        authed(get("/events/" + eventId + "/application-form"), fan)
                .andExpect(jsonPath("$.bankAccount").doesNotExist());
        authed(get("/events/" + eventId + "/application-form"), admin)
                .andExpect(jsonPath("$.bankAccount.bankName").value("한빛은행"));
        // 다른 회원은 양식을 못 저장한다 · 비로그인은 못 본다
        expectProblem(saveForm(fan, eventId, version + 2, form), 403, "FORBIDDEN");
        mockMvc.perform(get("/events/" + eventId + "/application-form")).andExpect(status().isUnauthorized());
    }

    @Test
    void 목록_카드의_가격과_마감은_빠지지_않은_종류와_양식_마감에서_나온다() throws Exception {
        TestTokens.Login admin = admin();
        String eventId = publish(admin, event(true));
        String list = "/events?from=" + at(1, 0).substring(0, 10) + "&to=" + at(3, 0).substring(0, 10);
        // 종류가 없으면 가격도 마감도 모른다
        mockMvc.perform(get(list)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].eventId").value(eventId))
                .andExpect(jsonPath("$.items[0].applyMethod").value("IN_APP"))
                .andExpect(jsonPath("$.items[0].minPrice").isEmpty())
                .andExpect(jsonPath("$.items[0].closesAt").isEmpty())
                .andExpect(jsonPath("$.items[0].applyClosed").value(false));

        Map<String, Object> form = form(List.of(ticket(null, "일반", 5000, 2), ticket(null, "후원", 10000, null)),
                List.of(), true);
        saveForm(admin, eventId, version(admin, eventId), form).andExpect(status().isOk());
        // 마감을 안 정하면 행사 시작
        mockMvc.perform(get(list))
                .andExpect(jsonPath("$.items[0].minPrice").value(5000))
                .andExpect(jsonPath("$.items[0].maxPrice").value(10000))
                .andExpect(jsonPath("$.items[0].closesAt").value(at(1, 19)));

        // 신청 기록이 있어 표시만 지운 종류도 가격에서 빠진다
        jdbc.update("UPDATE event_ticket_types SET deleted_at = now() WHERE price = 5000");
        jdbc.update("UPDATE event_application_forms SET closes_at = ?", java.sql.Timestamp.from(instant(1, 12)));
        mockMvc.perform(get(list))
                .andExpect(jsonPath("$.items[0].minPrice").value(10000))
                .andExpect(jsonPath("$.items[0].closesAt").value(at(1, 12)))
                .andExpect(jsonPath("$.items[0].applyClosed").value(false));
        clock.advance(java.time.Duration.between(clock.instant(), instant(1, 12)));
        // 마감이 지나도 목록에 신청 마감으로 남는다
        mockMvc.perform(get(list)).andExpect(jsonPath("$.items[0].applyClosed").value(true)).andExpect(jsonPath("$.total").value(1));
        mockMvc.perform(get("/events/" + eventId)).andExpect(status().isOk());
    }

    @Test
    void 양식_입력_규칙() throws Exception {
        TestTokens.Login admin = admin();
        String free = publish(admin, event(false));
        String paid = publish(admin, event(true));
        int v = version(admin, free);
        // 무료 행사에 유료 종류 · 유료 종류에 계좌 없음
        expectProblem(saveForm(admin, free, v, form(List.of(ticket(null, "후원", 1000, null)), List.of(), true)),
                400, "VALIDATION_FAILED");
        expectProblem(saveForm(admin, paid, version(admin, paid),
                form(List.of(ticket(null, "후원", 1000, null)), List.of(), false)), 400, "VALIDATION_FAILED");
        // 마감은 분 단위 · 시작 전
        Map<String, Object> late = form(List.of(ticket(null, "일반", 0, null)), List.of(), false);
        late.put("closesAt", at(1, 20));
        expectProblem(saveForm(admin, free, v, late), 400, "VALIDATION_FAILED");
        late.put("closesAt", instant(1, 18).plusSeconds(30).toString());
        expectProblem(saveForm(admin, free, v, late), 400, "VALIDATION_FAILED");
        // 객관식은 보기가 있어야, 단답은 보기 없이 · 같은 보기 두 번 · 없는 종류 · 없는 질문
        expectProblem(saveForm(admin, free, v, form(List.of(), List.of(choice(null, "포지션", true)), false)),
                400, "VALIDATION_FAILED");
        Map<String, Object> withOption = shortQ(null, "말", false);
        withOption.put("options", List.of("하나"));
        expectProblem(saveForm(admin, free, v, form(List.of(), List.of(withOption), false)), 400, "VALIDATION_FAILED");
        expectProblem(saveForm(admin, free, v, form(List.of(), List.of(choice(null, "포지션", true, "a", "a")), false)),
                400, "VALIDATION_FAILED");
        expectProblem(saveForm(admin, free, v,
                form(List.of(ticket(UUID.randomUUID().toString(), "일반", 0, null)), List.of(), false)),
                400, "VALIDATION_FAILED");
        expectProblem(saveForm(admin, free, v,
                form(List.of(), List.of(shortQ(UUID.randomUUID().toString(), "말", false)), false)),
                400, "VALIDATION_FAILED");
        // 정원 0 · 이름 없음
        expectProblem(saveForm(admin, free, v, form(List.of(ticket(null, "일반", 0, 0)), List.of(), false)),
                400, "VALIDATION_FAILED");
        expectProblem(saveForm(admin, free, v, form(List.of(ticket(null, " ", 0, null)), List.of(), false)),
                400, "VALIDATION_FAILED");
    }

    @Test
    void 신청자가_있으면_가격_질문_받을_정보_신청_중인_종류_빼기는_잠기고_더하기_정원_순서_마감은_된다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login fan = login();
        String eventId = publish(admin, event(true));
        saveForm(admin, eventId, version(admin, eventId), form(
                List.of(ticket(null, "일반", 0, 2), ticket(null, "학생", 0, null)),
                List.of(choice(null, "포지션", true, "댄서", "관객")), false)).andExpect(status().isOk());
        String general = ticketId(admin, eventId, 0);
        String student = ticketId(admin, eventId, 1);
        String question = questionId(admin, eventId, 0);
        apply(fan, eventId, applyBody(general, Map.of(question, "댄서"))).andExpect(status().isCreated());
        apply(login(), eventId, applyBody(general, Map.of(question, "관객"))).andExpect(status().isCreated());

        int v = version(admin, eventId);
        List<Map<String, Object>> tickets = List.of(ticket(general, "일반", 0, 2), ticket(student, "학생", 0, null));
        List<Map<String, Object>> questions = List.of(choice(question, "포지션", true, "댄서", "관객"));
        expectProblem(saveForm(admin, eventId, v,
                form(List.of(ticket(general, "일반", 5000, 2), ticket(student, "학생", 0, null)), questions, true)),
                409, "FORM_LOCKED");
        expectProblem(saveForm(admin, eventId, v,
                form(tickets, List.of(choice(question, "포지션", false, "댄서", "관객")), false)), 409, "FORM_LOCKED");
        expectProblem(saveForm(admin, eventId, v,
                form(tickets, List.of(choice(question, "포지션", true, "댄서", "관객"), shortQ(null, "말", false)),
                        false)), 409, "FORM_LOCKED");
        Map<String, Object> contact = form(tickets, questions, false);
        contact.put("collectContact", true);
        expectProblem(saveForm(admin, eventId, v, contact), 409, "FORM_LOCKED");
        expectProblem(saveForm(admin, eventId, v, form(List.of(ticket(student, "학생", 0, null)), questions, false)),
                409, "FORM_LOCKED");
        // 정원은 신청 중 수 아래로 못 내린다
        expectProblem(saveForm(admin, eventId, v,
                form(List.of(ticket(general, "일반", 0, 1), ticket(student, "학생", 0, null)), questions, false)),
                400, "VALIDATION_FAILED");
        // 신청 없는 종류 빼기 · 새 종류 · 이름 · 정원 · 순서 · 마감은 된다
        Map<String, Object> ok = form(List.of(ticket(null, "배틀 참가", 0, 16), ticket(general, "일반 입장", 0, 2)),
                questions, false);
        ok.put("closesAt", at(1, 12));
        saveForm(admin, eventId, v, ok).andExpect(status().isOk())
                .andExpect(jsonPath("$.manage.hasApplicants").value(true))
                .andExpect(jsonPath("$.tickets[*].name").value(Matchers.contains("배틀 참가", "일반 입장")))
                .andExpect(jsonPath("$.tickets[1].remaining").value(0))
                .andExpect(jsonPath("$.closesAt").value(at(1, 12)));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_ticket_types", Long.class)).isEqualTo(2);
        authed(get("/events/" + eventId), fan)
                .andExpect(jsonPath("$.apply.closesAt").value(at(1, 12)))
                .andExpect(jsonPath("$.apply.mine.ticketId").value(general));
    }

    @Test
    void 기록만_있는_종류를_빼면_지운_표시로_남고_다시_신청을_받지_않는다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login fan = login();
        String eventId = publish(admin, event(false));
        saveForm(admin, eventId, version(admin, eventId),
                form(List.of(ticket(null, "일반", 0, null), ticket(null, "학생", 0, null)), List.of(), false));
        String general = ticketId(admin, eventId, 0);
        String student = ticketId(admin, eventId, 1);
        apply(fan, eventId, applyBody(general, Map.of())).andExpect(status().isCreated());
        authed(delete("/events/" + eventId + "/applications/me"), fan).andExpect(status().isNoContent());

        saveForm(admin, eventId, version(admin, eventId), form(List.of(ticket(student, "학생", 0, null)), List.of(),
                false)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_ticket_types WHERE deleted_at IS NOT NULL",
                Long.class)).isEqualTo(1);
        expectProblem(apply(fan, eventId, applyBody(general, Map.of())), 400, "VALIDATION_FAILED");
        apply(fan, eventId, applyBody(student, Map.of())).andExpect(status().isCreated());
    }

    // ── 계좌 ──

    @Test
    void 검수_중_계좌를_바꾸면_회차_판이_오르고_공개_뒤에는_서비스_관리자만_바꾼다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login author = login();
        String eventId = id(create(author, event(true)).andExpect(status().isCreated()));
        Review seen = pending(admin);
        List<Map<String, Object>> tickets = List.of(ticket(null, "일반", 10000, null));
        saveForm(author, eventId, version(author, eventId), form(tickets, List.of(), true)).andExpect(status().isOk());
        authed(get("/events/" + eventId + "/application-form"), admin)
                .andExpect(jsonPath("$.bankAccount.accountNumber").value("123-456-7890"))
                .andExpect(jsonPath("$.manage").doesNotExist());
        expectProblem(approve(admin, seen), 409, "REVIEW_STALE");
        approve(admin, pending(admin)).andExpect(status().isNoContent());

        String ticket = ticketId(author, eventId, 0);
        Map<String, Object> other = form(List.of(ticket(ticket, "일반", 10000, null)), List.of(), true);
        other.put("bankAccount", Map.of("bankName", "다른은행", "accountNumber", "999-999", "accountHolder", "누군가"));
        expectProblem(saveForm(author, eventId, version(author, eventId), other), 409, "ACCOUNT_LOCKED");
        // 같은 계좌로 다른 칸만 고치는 건 된다
        saveForm(author, eventId, version(author, eventId),
                form(List.of(ticket(ticket, "일반 입장", 10000, null)), List.of(), true)).andExpect(status().isOk());

        // 서비스 관리자가 관리하는 행사는 바꿀 수 있다 · 공개 뒤 계좌를 처음 넣는 건 운영진도 된다
        String own = publish(admin, event(true));
        saveForm(admin, own, version(admin, own), form(List.of(ticket(null, "일반", 1000, null)), List.of(), true))
                .andExpect(status().isOk());
        saveForm(admin, own, version(admin, own), withTicketsOf(admin, own, other)).andExpect(status().isOk());

        TestTokens.Login author2 = login();
        String later = id(create(author2, event(true)).andExpect(status().isCreated()));
        approve(admin, pending(admin)).andExpect(status().isNoContent());
        saveForm(author2, later, version(author2, later), form(List.of(ticket(null, "무료", 0, null)), List.of(), false))
                .andExpect(status().isOk());
        saveForm(author2, later, version(author2, later),
                form(List.of(ticket(ticketId(author2, later, 0), "무료", 0, null), ticket(null, "후원", 5000, null)),
                        List.of(), true)).andExpect(status().isOk());
    }

    // ── 신청 ──

    @Test
    void 신청은_실명_동의_켠_항목_필수_질문_입금_확인을_보고_실명은_회원_정보에_넣는다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login fan = login();
        String eventId = publish(admin, event(true));
        Map<String, Object> form = form(List.of(ticket(null, "일반", 0, null), ticket(null, "후원", 10000, null)),
                List.of(choice(null, "포지션", true, "댄서", "관객"), shortQ(null, "하고 싶은 말", false)), true);
        form.put("collectContact", true);
        saveForm(admin, eventId, version(admin, eventId), form).andExpect(status().isOk());
        String free = ticketId(admin, eventId, 0);
        String paid = ticketId(admin, eventId, 1);
        String position = questionId(admin, eventId, 0);
        String words = questionId(admin, eventId, 1);

        Map<String, Object> body = applyBody(free, Map.of(position, "댄서"));
        body.put("contact", "010-1234-5678");
        body.remove("realName");
        expectProblem(apply(fan, eventId, body), 400, "REAL_NAME_REQUIRED");
        body.put("realName", "홍길동");
        expectInvalid(fan, eventId, body, "agreed", false);
        expectInvalid(fan, eventId, body, "contact", null);
        expectInvalid(fan, eventId, body, "affiliation", "크루");
        expectInvalid(fan, eventId, body, "depositorName", "홍길동");
        expectInvalid(fan, eventId, body, "answers", Map.of(position, "심사"));
        expectInvalid(fan, eventId, body, "answers", Map.of(words, "안녕"));
        expectInvalid(fan, eventId, body, "answers", Map.of(position, "댄서", UUID.randomUUID().toString(), "?"));
        expectInvalid(fan, eventId, body, "answers", Map.of(position, "댄서", words, "가".repeat(201)));
        Map<String, Object> paidBody = new HashMap<>(body);
        paidBody.put("ticketId", paid);
        expectInvalid(fan, eventId, paidBody, "depositorName", null);
        paidBody.put("depositorName", "홍길동");
        expectInvalid(fan, eventId, paidBody, "depositConfirmed", false);
        paidBody.put("depositConfirmed", true);
        // 실패한 신청은 실명도 넣지 않았다
        assertThat(jdbc.queryForObject("SELECT real_name FROM users WHERE id = ?", String.class, userId(fan))).isNull();

        String applicationId = JsonPath.read(apply(fan, eventId, paidBody).andExpect(status().isCreated())
                .andExpect(jsonPath("$.ticketId").value(paid))
                .andReturn().getResponse().getContentAsString(), "$.applicationId");
        assertThat(jdbc.queryForObject("SELECT real_name FROM users WHERE id = ?", String.class, userId(fan)))
                .isEqualTo("홍길동");
        Map<String, Object> row = jdbc.queryForMap("""
                SELECT price, contact, affiliation, depositor_name, answers::text AS answers, consent_version
                FROM event_applications""");
        assertThat(row).containsEntry("price", 10000).containsEntry("contact", "010-1234-5678")
                .containsEntry("depositor_name", "홍길동").containsEntry("consent_version", "2026-12");
        assertThat(row.get("affiliation")).isNull();
        assertThat((String) row.get("answers")).contains("댄서");
        authed(get("/events/" + eventId), fan)
                .andExpect(jsonPath("$.apply.mine.applicationId").value(applicationId));
        expectProblem(apply(fan, eventId, paidBody), 409, "APPLICATION_EXISTS");
        // 실명이 있으면 보낸 값은 무시
        TestTokens.Login named = login();
        jdbc.update("UPDATE users SET real_name = '김이름' WHERE id = ?", userId(named));
        Map<String, Object> other = new HashMap<>(body);
        other.put("realName", "다른이름");
        apply(named, eventId, other).andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT real_name FROM users WHERE id = ?", String.class, userId(named)))
                .isEqualTo("김이름");
        // 주최자도 자기 행사에 신청할 수 있다
        apply(admin, eventId, body).andExpect(status().isCreated());
    }

    @Test
    void 정원이_차면_TICKET_FULL_취소하면_자리가_다시_열리고_다시_신청은_새_행이며_네번째는_APPLY_LIMIT() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login fan = login();
        TestTokens.Login late = login();
        String eventId = publish(admin, event(false));
        saveForm(admin, eventId, version(admin, eventId),
                form(List.of(ticket(null, "일반", 0, 1), ticket(null, "관객", 0, null)), List.of(), false));
        String general = ticketId(admin, eventId, 0);
        String audience = ticketId(admin, eventId, 1);

        apply(fan, eventId, applyBody(general, Map.of())).andExpect(status().isCreated());
        expectProblem(apply(late, eventId, applyBody(general, Map.of())), 409, "TICKET_FULL");
        authed(get("/events/" + eventId), late).andExpect(jsonPath("$.apply.state").value("OPEN"))
                .andExpect(jsonPath("$.apply.tickets[0].full").value(true))
                .andExpect(jsonPath("$.apply.tickets[0].remaining").isEmpty())
                .andExpect(jsonPath("$.apply.tickets[1].full").value(false));
        apply(late, eventId, applyBody(audience, Map.of())).andExpect(status().isCreated());

        authed(delete("/events/" + eventId + "/applications/me"), fan).andExpect(status().isNoContent());
        expectProblem(authed(delete("/events/" + eventId + "/applications/me"), fan), 404,
                "EVENT_APPLICATION_NOT_FOUND");
        authed(get("/events/" + eventId), fan).andExpect(jsonPath("$.apply.tickets[0].full").value(false))
                .andExpect(jsonPath("$.apply.mine").doesNotExist());
        // 무료 신청 취소는 알림이 없다
        assertThat(count("SELECT count(*) FROM notifications")).isZero();

        apply(fan, eventId, applyBody(general, Map.of())).andExpect(status().isCreated());
        authed(delete("/events/" + eventId + "/applications/me"), fan).andExpect(status().isNoContent());
        apply(fan, eventId, applyBody(general, Map.of())).andExpect(status().isCreated());
        authed(delete("/events/" + eventId + "/applications/me"), fan).andExpect(status().isNoContent());
        expectProblem(apply(fan, eventId, applyBody(general, Map.of())), 409, "APPLY_LIMIT");
        assertThat(count("SELECT count(*) FROM event_applications WHERE user_id = " + userId(fan))).isEqualTo(3);
        assertThat(count("SELECT applied_count FROM event_ticket_types WHERE public_id = '" + general + "'")).isZero();
    }

    @Test
    void 모든_종류가_차면_FULL() throws Exception {
        TestTokens.Login admin = admin();
        String eventId = publish(admin, event(false));
        saveForm(admin, eventId, version(admin, eventId), form(List.of(ticket(null, "일반", 0, 1)), List.of(), false));
        apply(login(), eventId, applyBody(ticketId(admin, eventId, 0), Map.of())).andExpect(status().isCreated());
        mockMvc.perform(get("/events/" + eventId)).andExpect(jsonPath("$.apply.state").value("FULL"))
                .andExpect(jsonPath("$.apply.mine").doesNotExist());
    }

    @Test
    void 유료_신청을_취소하면_취소한_사람_빼고_행사_관리자에게_환불_대상_알림() throws Exception {
        TestTokens.Login admin = admin();
        Club c = club(admin);
        TestTokens.Login manager = c.joinWithRole("행사담당", "CLUB_MANAGE");
        TestTokens.Login fan = login();
        String eventId = publish(admin, event(true), c.id);
        saveForm(admin, eventId, version(admin, eventId),
                form(List.of(ticket(null, "후원", 10000, null)), List.of(), true)).andExpect(status().isOk());
        String paid = ticketId(admin, eventId, 0);
        Map<String, Object> body = applyBody(paid, Map.of());
        body.put("depositorName", "입금자");
        body.put("depositConfirmed", true);
        apply(fan, eventId, body).andExpect(status().isCreated());
        apply(manager, eventId, body).andExpect(status().isCreated());

        authed(delete("/events/" + eventId + "/applications/me"), fan).andExpect(status().isNoContent());
        assertThat(recipients("EVENT_APPLICATION_CANCELED")).containsExactlyInAnyOrder(userId(admin), userId(manager));
        authed(get("/me/notifications"), manager).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].body").value(Matchers.endsWith("님이 '신청 행사' 유료 신청을 취소했어요 (환불 대상)")))
                .andExpect(jsonPath("$.items[0].target.eventId").value(eventId));

        jdbc.update("DELETE FROM notifications");
        authed(delete("/events/" + eventId + "/applications/me"), manager).andExpect(status().isNoContent());
        assertThat(recipients("EVENT_APPLICATION_CANCELED")).containsExactly(userId(admin));
    }

    @Test
    void 마감이_지나면_신청도_취소도_APPLY_CLOSED_시작이_앞당겨지면_시작이_마감() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login fan = login();
        String eventId = publish(admin, event(false));
        Map<String, Object> form = form(List.of(ticket(null, "일반", 0, null)), List.of(), false);
        form.put("closesAt", at(1, 12));
        saveForm(admin, eventId, version(admin, eventId), form).andExpect(status().isOk());
        String general = ticketId(admin, eventId, 0);
        apply(fan, eventId, applyBody(general, Map.of())).andExpect(status().isCreated());

        // 서비스 관리자가 시작을 마감보다 앞으로 옮기면 시작이 마감
        Map<String, Object> earlier = event(false);
        earlier.put("startsAt", at(1, 10));
        edit(admin, eventId, version(admin, eventId), earlier).andExpect(status().isOk())
                .andExpect(jsonPath("$.apply.closesAt").value(at(1, 10)));

        fan = moveTo(instant(1, 10), fan);
        admin = testTokens.again(admin, ClientType.APP);
        expectProblem(authed(delete("/events/" + eventId + "/applications/me"), fan), 409, "APPLY_CLOSED");
        expectProblem(apply(login(), eventId, applyBody(general, Map.of())), 409, "APPLY_CLOSED");
        authed(get("/events/" + eventId), fan).andExpect(jsonPath("$.apply.state").value("CLOSED"))
                .andExpect(jsonPath("$.apply.mine.ticketId").value(general));
    }

    @Test
    void 신청을_받지_않는_행사() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login author = login();
        // 앱 신청이 아님: 상세 칸이 비고 신청은 APPLY_CLOSED
        Map<String, Object> onsite = event(false);
        onsite.put("applyMethod", "ONSITE");
        String onsiteId = publish(admin, onsite);
        mockMvc.perform(get("/events/" + onsiteId)).andExpect(jsonPath("$.apply").doesNotExist());
        saveForm(admin, onsiteId, version(admin, onsiteId), form(List.of(ticket(null, "일반", 0, null)), List.of(),
                false)).andExpect(status().isOk());
        expectProblem(apply(login(), onsiteId, applyBody(ticketId(admin, onsiteId, 0), Map.of())), 409,
                "APPLY_CLOSED");
        // 양식 없음
        String bare = publish(admin, event(false));
        expectProblem(apply(login(), bare, applyBody(UUID.randomUUID().toString(), Map.of())), 409, "APPLY_CLOSED");
        // 검수 대기 행사: 회원에게는 없는 행사, 관리자는 양식을 본다
        String review = id(create(author, event(false)).andExpect(status().isCreated()));
        saveForm(author, review, version(author, review), form(List.of(ticket(null, "일반", 0, null)), List.of(),
                false)).andExpect(status().isOk());
        authed(get("/events/" + review + "/application-form"), author).andExpect(status().isOk());
        expectProblem(authed(get("/events/" + review + "/application-form"), login()), 404, "EVENT_NOT_FOUND");
        expectProblem(apply(login(), review, applyBody(ticketId(author, review, 0), Map.of())), 404,
                "EVENT_NOT_FOUND");
        // 취소된 행사
        String canceled = publish(admin, event(false));
        saveForm(admin, canceled, version(admin, canceled), form(List.of(ticket(null, "일반", 0, null)), List.of(),
                false)).andExpect(status().isOk());
        String t = ticketId(admin, canceled, 0);
        authed(post("/events/" + canceled + "/cancel"), admin).andExpect(status().isNoContent());
        expectProblem(apply(login(), canceled, applyBody(t, Map.of())), 409, "EVENT_CANCELED");
        mockMvc.perform(get("/events/" + canceled)).andExpect(jsonPath("$.apply.state").value("CLOSED"));
        expectProblem(saveForm(admin, canceled, version(admin, canceled), form(List.of(), List.of(), false)), 409,
                "EVENT_CANCELED");
    }

    // ── 행사와 함께 ──

    @Test
    void 신청_중인_사람이_있으면_행사를_지우지도_유료를_끄지도_신청_방식을_바꾸지도_못한다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login fan = login();
        String eventId = publish(admin, event(true));
        saveForm(admin, eventId, version(admin, eventId),
                form(List.of(ticket(null, "일반", 0, null), ticket(null, "후원", 1000, null)), List.of(), true));
        apply(fan, eventId, applyBody(ticketId(admin, eventId, 0), Map.of())).andExpect(status().isCreated());

        expectProblem(authed(delete("/events/" + eventId), admin), 409, "EVENT_HAS_APPLICANTS");
        expectProblem(edit(admin, eventId, version(admin, eventId), event(false)), 400, "VALIDATION_FAILED");
        Map<String, Object> external = event(true);
        external.put("applyMethod", "EXTERNAL");
        external.put("externalUrl", "https://forms.example.com/a");
        expectProblem(edit(admin, eventId, version(admin, eventId), external), 409, "EVENT_HAS_APPLICANTS");

        // 신청이 모두 취소되면 지울 수 있다
        authed(delete("/events/" + eventId + "/applications/me"), fan).andExpect(status().isNoContent());
        authed(delete("/events/" + eventId), admin).andExpect(status().isNoContent());
    }

    @Test
    void 신청_방식을_바꾸는_수정본은_그사이_신청이_생기면_승인되지_않는다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login author = login();
        String eventId = id(create(author, event(false)).andExpect(status().isCreated()));
        approve(admin, pending(admin)).andExpect(status().isNoContent());
        saveForm(author, eventId, version(author, eventId), form(List.of(ticket(null, "일반", 0, null)), List.of(),
                false)).andExpect(status().isOk());
        Map<String, Object> onsite = event(false);
        onsite.put("applyMethod", "ONSITE");
        edit(author, eventId, version(author, eventId), onsite).andExpect(status().isOk());
        apply(login(), eventId, applyBody(ticketId(author, eventId, 0), Map.of())).andExpect(status().isCreated());

        expectProblem(approve(admin, pending(admin)), 409, "EVENT_HAS_APPLICANTS");
        // 신청이 있는 동안에는 다시 낼 수도 없다
        expectProblem(edit(author, eventId, version(author, eventId), onsite), 409, "EVENT_HAS_APPLICANTS");
    }

    // ── 명단 · 내보내기 (16-2) ──

    @Test
    void 명단은_취소한_신청도_신청_순으로_보이고_권한을_잃은_운영진은_못_본다() throws Exception {
        TestTokens.Login admin = admin();
        Club c = club(admin);
        TestTokens.Login manager = c.joinWithRole("행사담당", "CLUB_MANAGE");
        TestTokens.Login fan = login();
        TestTokens.Login other = login();
        String eventId = publish(admin, event(false), c.id);
        Map<String, Object> form = form(List.of(ticket(null, "일반", 0, 10)),
                List.of(choice(null, "포지션", true, "댄서", "관객")), false);
        form.put("collectContact", true);
        saveForm(admin, eventId, version(admin, eventId), form).andExpect(status().isOk());
        String general = ticketId(admin, eventId, 0);
        String position = questionId(admin, eventId, 0);
        Map<String, Object> body = applyBody(general, Map.of(position, "댄서"));
        body.put("contact", "010-1111-2222");
        apply(fan, eventId, body).andExpect(status().isCreated());
        authed(delete("/events/" + eventId + "/applications/me"), fan).andExpect(status().isNoContent());
        apply(other, eventId, body).andExpect(status().isCreated());

        authed(get("/events/" + eventId + "/applications"), manager).andExpect(status().isOk())
                .andExpect(jsonPath("$.tickets[0].appliedCount").value(1))
                .andExpect(jsonPath("$.questions[0].label").value("포지션"))
                .andExpect(jsonPath("$.purged").value(false))
                .andExpect(jsonPath("$.applicants.length()").value(2))
                .andExpect(jsonPath("$.applicants[0].status").value("CANCELED"))
                .andExpect(jsonPath("$.applicants[0].cancelReason").value("SELF"))
                .andExpect(jsonPath("$.applicants[1].status").value("APPLIED"))
                .andExpect(jsonPath("$.applicants[1].realName").value("홍길동"))
                .andExpect(jsonPath("$.applicants[1].contact").value("010-1111-2222"))
                .andExpect(jsonPath("$.applicants[1].answers['" + position + "']").value("댄서"));
        expectProblem(authed(get("/events/" + eventId + "/applications"), fan), 403, "FORBIDDEN");
        jdbc.update("DELETE FROM club_role_permissions WHERE permission = 'CLUB_MANAGE'");
        expectProblem(authed(get("/events/" + eventId + "/applications"), manager), 403, "FORBIDDEN");
        expectProblem(authed(post("/events/" + eventId + "/applications/exports"), manager), 403, "FORBIDDEN");
    }

    @Test
    void 행사가_끝나고_30일이_지나면_명단과_CSV에서_개인_정보가_빠진다() throws Exception {
        TestTokens.Login admin = admin();
        String eventId = publish(admin, event(false));
        saveForm(admin, eventId, version(admin, eventId),
                form(List.of(ticket(null, "일반", 0, null)), List.of(shortQ(null, "말", true)), false));
        String q = questionId(admin, eventId, 0);
        apply(login(), eventId, applyBody(ticketId(admin, eventId, 0), Map.of(q, "비밀 답"))).andExpect(status().isCreated());

        admin = moveTo(instant(1, 22).plus(Duration.ofDays(30)).minusSeconds(60), admin);
        authed(get("/events/" + eventId + "/applications"), admin)
                .andExpect(jsonPath("$.purged").value(false))
                .andExpect(jsonPath("$.applicants[0].realName").value("홍길동"));
        admin = moveTo(instant(1, 22).plus(Duration.ofDays(30)), admin);
        authed(get("/events/" + eventId + "/applications"), admin)
                .andExpect(jsonPath("$.purged").value(true))
                .andExpect(jsonPath("$.applicants[0].nickname").isNotEmpty())
                .andExpect(jsonPath("$.applicants[0].realName").doesNotExist())
                .andExpect(jsonPath("$.applicants[0].answers").isEmpty());
        String csv = authed(post("/events/" + eventId + "/applications/exports"), admin).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(csv).doesNotContain("홍길동").doesNotContain("비밀 답");
    }

    @Test
    void CSV는_BOM_머리_수식_주입_막기_이스케이프와_내보내기_기록() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login fan = login();
        String eventId = publish(admin, event(true));
        Map<String, Object> form = form(List.of(ticket(null, "후원", 5000, null)),
                List.of(shortQ(null, "하고 싶은 말", false)), true);
        form.put("collectAffiliation", true);
        saveForm(admin, eventId, version(admin, eventId), form).andExpect(status().isOk());
        String q = questionId(admin, eventId, 0);
        Map<String, Object> body = applyBody(ticketId(admin, eventId, 0), Map.of(q, "안녕, \"반가워\"\n또 봐"));
        body.put("affiliation", "=HYPERLINK(\"x\")");
        body.put("depositorName", "@입금자");
        body.put("depositConfirmed", true);
        apply(fan, eventId, body).andExpect(status().isCreated());

        byte[] bytes = authed(post("/events/" + eventId + "/applications/exports"), admin)
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string(HttpHeaders.CONTENT_DISPOSITION, Matchers.containsString(
                                "scene-applicants-" + eventId.substring(0, 8) + "-" + TODAY.toString().replace("-", "")
                                        + ".csv")))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(bytes[0]).isEqualTo((byte) 0xEF);
        String csv = new String(bytes, java.nio.charset.StandardCharsets.UTF_8).substring(1);
        String[] lines = csv.split("\r\n");
        assertThat(lines[0]).isEqualTo("닉네임,실명,종류,가격,상태,신청 시각,취소 시각,소속,입금자명,하고 싶은 말");
        assertThat(csv).contains(",홍길동,후원,5000,신청,")
                .contains(",\"'=HYPERLINK(\"\"x\"\")\",'@입금자,\"안녕, \"\"반가워\"\"\n또 봐\"");
        assertThat(jdbc.queryForMap("SELECT exported_by_user_id, row_count FROM event_roster_exports"))
                .containsEntry("exported_by_user_id", userId(admin)).containsEntry("row_count", 1);
    }

    @Test
    void 셀_수식_주입_막기와_이스케이프() {
        assertThat(EventRosterService.cell("+82 10")).isEqualTo("'+82 10");
        assertThat(EventRosterService.cell("-1")).isEqualTo("'-1");
        assertThat(EventRosterService.cell("\tx")).isEqualTo("'\tx");
        assertThat(EventRosterService.cell("a\rb")).isEqualTo("\"a\rb\"");
        assertThat(EventRosterService.cell("평범")).isEqualTo("평범");
    }

    // ── 행사 취소 · 일시 변경 알림 (16-2) ──

    @Test
    void 행사를_취소하면_신청_중인_사람에게만_알림() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login fan = login();
        TestTokens.Login gone = login();
        String eventId = publish(admin, event(false));
        saveForm(admin, eventId, version(admin, eventId), form(List.of(ticket(null, "일반", 0, null)), List.of(), false));
        String t = ticketId(admin, eventId, 0);
        apply(fan, eventId, applyBody(t, Map.of())).andExpect(status().isCreated());
        apply(gone, eventId, applyBody(t, Map.of())).andExpect(status().isCreated());
        authed(delete("/events/" + eventId + "/applications/me"), gone).andExpect(status().isNoContent());

        authed(post("/events/" + eventId + "/cancel"), admin).andExpect(status().isNoContent());
        assertThat(recipients("EVENT_CANCELED")).containsExactly(userId(fan));
        authed(get("/me/notifications"), fan)
                .andExpect(jsonPath("$.items[0].body").value("'신청 행사' 행사가 취소됐어요"))
                .andExpect(jsonPath("$.items[0].target.eventId").value(eventId));
        // 신청 행은 그대로
        assertThat(count("SELECT count(*) FROM event_applications WHERE status = 'APPLIED'")).isEqualTo(1);
    }

    @Test
    void 일시_장소가_바뀌면_신청_중인_사람에게_바뀔_때마다_알림() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login author = login();
        TestTokens.Login fan = login();
        String direct = publish(admin, event(false));
        saveForm(admin, direct, version(admin, direct), form(List.of(ticket(null, "일반", 0, null)), List.of(), false));
        apply(fan, direct, applyBody(ticketId(admin, direct, 0), Map.of())).andExpect(status().isCreated());

        // 설명만 바뀌면 없음
        Map<String, Object> described = event(false);
        described.put("description", "라인업");
        edit(admin, direct, version(admin, direct), described).andExpect(status().isOk());
        assertThat(recipients("EVENT_CHANGED")).isEmpty();
        // 서비스 관리자 직접 수정: 장소 · 일시 각각 알림
        Map<String, Object> moved = new LinkedHashMap<>(described);
        moved.put("placeName", "다른 연습실");
        edit(admin, direct, version(admin, direct), moved).andExpect(status().isOk());
        clock.advance(Duration.ofMinutes(1));
        moved.put("startsAt", at(1, 18));
        edit(testTokens.again(admin, ClientType.APP), direct, version(admin, direct), moved)
                .andExpect(status().isOk());
        assertThat(recipients("EVENT_CHANGED")).containsExactly(userId(fan), userId(fan));
        authed(get("/me/notifications"), fan)
                .andExpect(jsonPath("$.items[0].body").value("'신청 행사' 일시 · 장소가 바뀌었어요"));

        // 수정본 승인
        jdbc.update("DELETE FROM notifications");
        String reviewed = id(create(author, event(false)).andExpect(status().isCreated()));
        approve(admin, pending(admin)).andExpect(status().isNoContent());
        saveForm(author, reviewed, version(author, reviewed),
                form(List.of(ticket(null, "일반", 0, null)), List.of(), false));
        apply(fan, reviewed, applyBody(ticketId(author, reviewed, 0), Map.of())).andExpect(status().isCreated());
        Map<String, Object> later = event(false);
        later.put("startsAt", at(2, 19));
        later.put("endsAt", at(2, 22));
        edit(author, reviewed, version(author, reviewed), later).andExpect(status().isOk());
        assertThat(recipients("EVENT_CHANGED")).isEmpty();
        approve(admin, pending(admin)).andExpect(status().isNoContent());
        assertThat(recipients("EVENT_CHANGED")).containsExactly(userId(fan));
    }

    // ── 내가 신청한 행사 ──

    @Test
    void 내가_신청한_행사는_행사마다_마지막_신청을_다가오는_것과_지난_것으로_나눈다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login fan = login();
        String soon = publish(admin, event(false, "곧", at(1, 19), at(1, 22)));
        String later = publish(admin, event(false, "나중", at(3, 19), at(3, 22)));
        String gone = publish(admin, event(false, "지움", at(2, 19), at(2, 22)));
        for (String e : List.of(soon, later, gone)) {
            saveForm(admin, e, version(admin, e), form(List.of(ticket(null, "일반", 0, null)), List.of(), false));
        }
        apply(fan, later, applyBody(ticketId(admin, later, 0), Map.of())).andExpect(status().isCreated());
        apply(fan, soon, applyBody(ticketId(admin, soon, 0), Map.of())).andExpect(status().isCreated());
        authed(delete("/events/" + soon + "/applications/me"), fan).andExpect(status().isNoContent());
        apply(fan, gone, applyBody(ticketId(admin, gone, 0), Map.of())).andExpect(status().isCreated());
        authed(delete("/events/" + gone + "/applications/me"), fan).andExpect(status().isNoContent());
        authed(delete("/events/" + gone), admin).andExpect(status().isNoContent());

        authed(get("/me/applications"), fan).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].event.eventId").value(Matchers.contains(soon, later)))
                .andExpect(jsonPath("$.items[0].status").value("CANCELED"))
                .andExpect(jsonPath("$.items[0].cancelReason").value("SELF"))
                .andExpect(jsonPath("$.items[1].status").value("APPLIED"))
                .andExpect(jsonPath("$.items[1].ticketName").value("일반"))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
        // 다시 신청하면 마지막 신청이 보인다
        apply(fan, soon, applyBody(ticketId(admin, soon, 0), Map.of())).andExpect(status().isCreated());
        authed(get("/me/applications?scope=UPCOMING"), fan)
                .andExpect(jsonPath("$.items[0].status").value("APPLIED"));

        fan = moveTo(instant(2, 0), fan);
        authed(get("/me/applications?scope=PAST"), fan)
                .andExpect(jsonPath("$.items[*].event.eventId").value(Matchers.contains(soon)));
        authed(get("/me/applications"), fan)
                .andExpect(jsonPath("$.items[*].event.eventId").value(Matchers.contains(later)));
        expectProblem(authed(get("/me/applications?cursor=bad"), fan), 400, "VALIDATION_FAILED");
    }

    @Test
    void 내가_신청한_행사는_30개씩_커서로_넘긴다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login fan = login();
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 31; i++) {
            String e = publish(admin, event(false, "행사" + i, at(1, 10), at(1, 12)));
            jdbc.update("""
                    INSERT INTO event_ticket_types (event_id, position, name, price)
                    SELECT id, 0, '일반', 0 FROM events WHERE public_id = ?::uuid""", e);
            jdbc.update("""
                    INSERT INTO event_applications (event_id, ticket_type_id, user_id, price, consent_version, applied_at)
                    SELECT t.event_id, t.id, ?, 0, '2026-12', now() FROM event_ticket_types t
                    JOIN events e ON e.id = t.event_id WHERE e.public_id = ?::uuid""", userId(fan), e);
            ids.add(e);
        }
        String first = authed(get("/me/applications"), fan).andExpect(jsonPath("$.items.length()").value(30))
                .andExpect(jsonPath("$.items[0].event.eventId").value(ids.get(0)))
                .andReturn().getResponse().getContentAsString();
        String cursor = JsonPath.read(first, "$.nextCursor");
        authed(get("/me/applications?cursor=" + cursor), fan)
                .andExpect(jsonPath("$.items[*].event.eventId").value(Matchers.contains(ids.get(30))))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
    }

    // ── 도우미 ──

    private static String at(int days, int hour) {
        return instant(days, hour).toString();
    }

    private static Instant instant(int days, int hour) {
        return SceneTime.startOf(TODAY.plusDays(days)).plusSeconds(hour * 3600L);
    }

    private TestTokens.Login moveTo(Instant at, TestTokens.Login login) {
        clock.advance(Duration.between(clock.instant(), at));
        return testTokens.again(login, ClientType.APP);
    }

    private static Map<String, Object> event(boolean paid) {
        return event(paid, "신청 행사", at(1, 19), at(1, 22));
    }

    private static Map<String, Object> event(boolean paid, String title, String startsAt, String endsAt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("kind", "BATTLE");
        body.put("title", title);
        body.put("startsAt", startsAt);
        body.put("endsAt", endsAt);
        body.put("region", "SEOUL");
        body.put("placeName", "연습실");
        body.put("address", "서울 마포구 어딘가 1");
        body.put("paid", paid);
        body.put("applyMethod", "IN_APP");
        return body;
    }

    private static Map<String, Object> ticket(String ticketId, String name, int price, Integer capacity) {
        Map<String, Object> t = new LinkedHashMap<>();
        if (ticketId != null) {
            t.put("ticketId", ticketId);
        }
        t.put("name", name);
        t.put("price", price);
        if (capacity != null) {
            t.put("capacity", capacity);
        }
        return t;
    }

    private static Map<String, Object> choice(String questionId, String label, boolean required, String... options) {
        Map<String, Object> q = new LinkedHashMap<>();
        if (questionId != null) {
            q.put("questionId", questionId);
        }
        q.put("label", label);
        q.put("kind", "CHOICE");
        q.put("options", List.of(options));
        q.put("required", required);
        return q;
    }

    private static Map<String, Object> shortQ(String questionId, String label, boolean required) {
        Map<String, Object> q = choice(questionId, label, required);
        q.put("kind", "SHORT");
        return q;
    }

    private static Map<String, Object> form(List<Map<String, Object>> tickets, List<Map<String, Object>> questions,
            boolean account) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("collectContact", false);
        body.put("collectAffiliation", false);
        body.put("tickets", tickets);
        body.put("questions", questions);
        if (account) {
            body.put("bankAccount", Map.of("bankName", "한빛은행", "accountNumber", "123-456-7890",
                    "accountHolder", "행사팀"));
        }
        return body;
    }

    /** {@code form}의 종류 칸을 지금 양식의 종류 ID로 채운다 (이름 · 가격 그대로) */
    private Map<String, Object> withTicketsOf(TestTokens.Login login, String eventId, Map<String, Object> form)
            throws Exception {
        String page = authed(get("/events/" + eventId + "/application-form"), login).andReturn().getResponse()
                .getContentAsString();
        List<Map<String, Object>> tickets = JsonPath.read(page, "$.tickets");
        Map<String, Object> copy = new LinkedHashMap<>(form);
        copy.put("tickets", tickets.stream().map(t -> ticket((String) t.get("ticketId"), (String) t.get("name"),
                (Integer) t.get("price"), (Integer) t.get("capacity"))).toList());
        return copy;
    }

    private static Map<String, Object> applyBody(String ticketId, Map<String, String> answers) {
        Map<String, Object> body = new HashMap<>();
        body.put("ticketId", ticketId);
        body.put("realName", "홍길동");
        body.put("answers", answers);
        body.put("agreed", true);
        return body;
    }

    private ResultActions saveForm(TestTokens.Login login, String eventId, int version, Map<String, Object> form)
            throws Exception {
        Map<String, Object> body = new LinkedHashMap<>(form);
        body.put("version", version);
        return authed(put("/events/" + eventId + "/application-form").contentType(MediaType.APPLICATION_JSON)
                .content(json(body)), login);
    }

    private ResultActions apply(TestTokens.Login login, String eventId, Map<String, Object> body) throws Exception {
        return authed(post("/events/" + eventId + "/applications").contentType(MediaType.APPLICATION_JSON)
                .content(json(body)), login);
    }

    private void expectInvalid(TestTokens.Login login, String eventId, Map<String, Object> body, String key,
            Object value) throws Exception {
        Map<String, Object> changed = new HashMap<>(body);
        changed.put(key, value);
        expectProblem(apply(login, eventId, changed), 400, "VALIDATION_FAILED");
    }

    private String ticketId(TestTokens.Login login, String eventId, int index) throws Exception {
        return JsonPath.read(authed(get("/events/" + eventId + "/application-form"), login).andReturn().getResponse()
                .getContentAsString(), "$.tickets[" + index + "].ticketId");
    }

    private String questionId(TestTokens.Login login, String eventId, int index) throws Exception {
        return JsonPath.read(authed(get("/events/" + eventId + "/application-form"), login).andReturn().getResponse()
                .getContentAsString(), "$.questions[" + index + "].questionId");
    }

    private ResultActions edit(TestTokens.Login login, String eventId, int version, Map<String, Object> event)
            throws Exception {
        return authed(put("/events/" + eventId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + version + ",\"event\":" + json(event) + "}"), login);
    }

    private int version(TestTokens.Login login, String eventId) throws Exception {
        return JsonPath.read(authed(get("/events/" + eventId), login).andReturn().getResponse().getContentAsString(),
                "$.manage.version");
    }

    record Review(String id, int version) {
    }

    private Review pending(TestTokens.Login admin) throws Exception {
        String page = authed(get("/admin/reviews?status=PENDING"), admin).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return new Review(JsonPath.read(page, "$.items[0].reviewId"), JsonPath.read(page, "$.items[0].version"));
    }

    private ResultActions approve(TestTokens.Login admin, Review review) throws Exception {
        return authed(post("/admin/reviews/" + review.id + "/approve").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + review.version + "}"), admin);
    }

    private String publish(TestTokens.Login admin, Map<String, Object> event) throws Exception {
        return publish(admin, event, null);
    }

    private String publish(TestTokens.Login admin, Map<String, Object> event, String hostClubId) throws Exception {
        return id(create(admin, event, hostClubId).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PUBLISHED")));
    }

    private ResultActions create(TestTokens.Login login, Map<String, Object> event) throws Exception {
        return create(login, event, null);
    }

    private ResultActions create(TestTokens.Login login, Map<String, Object> event, String hostClubId)
            throws Exception {
        String body = "{" + (hostClubId == null ? "" : "\"hostClubId\":\"" + hostClubId + "\",")
                + "\"event\":" + json(event) + "}";
        return authed(post("/events").contentType(MediaType.APPLICATION_JSON).content(body), login);
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.eventId");
    }

    private List<Long> recipients(String type) {
        return jdbc.queryForList("SELECT user_id FROM notifications WHERE type = ?", Long.class, type);
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private static String json(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Map<?, ?> map) {
            return map.entrySet().stream()
                    .map(e -> "\"" + e.getKey() + "\":" + json(e.getValue()))
                    .collect(Collectors.joining(",", "{", "}"));
        }
        if (value instanceof List<?> list) {
            return list.stream().map(EventApplicationApiTest::json).collect(Collectors.joining(",", "[", "]"));
        }
        if (value instanceof Boolean || value instanceof Number) {
            return value.toString();
        }
        return "\"" + value.toString().replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
                + "\"";
    }

    private Club club(TestTokens.Login owner) throws Exception {
        String name = "크루" + UUID.randomUUID().toString().substring(0, 6);
        String location = authed(post("/clubs").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"CREW\",\"name\":\"" + name + "\",\"region\":\"SEOUL\"}"), owner)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        return new Club(location.substring("/clubs/".length()));
    }

    final class Club {
        final String id;

        Club(String id) {
            this.id = id;
        }

        TestTokens.Login joinWithRole(String roleName, String permission) {
            jdbc.update("INSERT INTO club_roles (club_id, name) SELECT id, ? FROM clubs WHERE public_id = ?::uuid",
                    roleName, id);
            jdbc.update("""
                    INSERT INTO club_role_permissions (role_id, permission)
                    SELECT r.id, ? FROM club_roles r JOIN clubs c ON c.id = r.club_id
                    WHERE c.public_id = ?::uuid AND r.name = ?
                    """, permission, id, roleName);
            TestTokens.Login login = login();
            jdbc.update("""
                    INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                    SELECT c.id, ?, 'ACTIVE', r.id, now() FROM clubs c JOIN club_roles r ON r.club_id = c.id
                    WHERE c.public_id = ?::uuid AND r.name = ?
                    """, userId(login), id, roleName);
            return login;
        }
    }

    private TestTokens.Login login() {
        return testTokens.login(UserStatus.ACTIVE, ClientType.APP);
    }

    private TestTokens.Login admin() {
        TestTokens.Login login = login();
        jdbc.update("INSERT INTO service_admins (user_id) SELECT id FROM users WHERE public_id = ?",
                login.userPublicId());
        return login;
    }

    private long userId(TestTokens.Login login) {
        return jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, login.userPublicId());
    }

    private ResultActions authed(MockHttpServletRequestBuilder request, TestTokens.Login login) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken()));
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
    }
}
