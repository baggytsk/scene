package scene.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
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
import scene.photo.PhotoPurpose;
import scene.photo.PhotoService;
import scene.photo.TestImages;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 행사 등록 · 새 행사 검수 (FN-9 · FN-51). 진짜 토큰 · 필터 체인 · DB, 시계는 MutableClock 기준 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class,
        InMemoryPhotoStorage.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class EventApiTest {

    static final LocalDate TODAY = SceneTime.date(MutableClock.BASE);

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TestTokens testTokens;

    @Autowired
    MutableClock clock;

    @Autowired
    PhotoService photoService;

    // ── 권한 ──

    @Test
    void 검수_대기_행사는_등록자와_서비스_관리자만_보고_고치기는_등록자만() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login author = login();
        TestTokens.Login other = login();
        String eventId = id(create(author, event()).andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, org.hamcrest.Matchers.startsWith("/events/")))
                .andExpect(jsonPath("$.status").value("REVIEW"))
                .andExpect(jsonPath("$.manage.manageable").value(true))
                .andExpect(jsonPath("$.manage.review.kind").value("NEW"))
                .andExpect(jsonPath("$.host.nickname").isNotEmpty()));

        expectProblem(mockMvc.perform(get("/events/" + eventId)), 404, "EVENT_NOT_FOUND");
        expectProblem(authed(get("/events/" + eventId), other), 404, "EVENT_NOT_FOUND");
        authed(get("/events/" + eventId), author).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("private")));
        authed(get("/events/" + eventId), admin).andExpect(status().isOk())
                .andExpect(jsonPath("$.manage.manageable").value(false));

        expectProblem(edit(other, eventId, 1, event()), 403, "FORBIDDEN");
        expectProblem(edit(admin, eventId, 1, event()), 403, "FORBIDDEN");
        expectProblem(authed(get("/admin/reviews?status=PENDING"), author), 403, "FORBIDDEN");
        expectProblem(authed(get("/admin/pending-counts"), author), 403, "FORBIDDEN");
        authed(get("/admin/pending-counts"), admin).andExpect(jsonPath("$.reviews").value(1))
                .andExpect(jsonPath("$.reports").value(0));
        mockMvc.perform(get("/admin/reviews?status=PENDING")).andExpect(status().isUnauthorized());
        expectProblem(authed(get("/events/" + UUID.randomUUID()), author), 404, "EVENT_NOT_FOUND");

        // 정지된 서비스 관리자는 검수하지 못한다 (정지 회원 거부)
        jdbc.update("UPDATE users SET status = 'SUSPENDED' WHERE public_id = ?", admin.userPublicId());
        expectProblem(authed(get("/admin/reviews?status=PENDING"), admin), 403, "ACCOUNT_SUSPENDED");
    }

    @Test
    void 동아리_명의는_CLUB_MANAGE가_있어야_고르고_같은_권한자가_고치며_권한을_잃으면_못_고친다() throws Exception {
        Club c = club();
        TestTokens.Login member = c.join("멤버");
        TestTokens.Login manager = c.joinWithRole("행사담당", "CLUB_MANAGE");

        Map<String, Object> clubEvent = event();
        expectProblem(create(member, clubEvent, c.id), 403, "FORBIDDEN");
        expectProblem(create(member, clubEvent, UUID.randomUUID().toString()), 404, "CLUB_NOT_FOUND");
        String eventId = id(create(manager, clubEvent, c.id).andExpect(status().isCreated())
                .andExpect(jsonPath("$.host.club.name").value(c.name))
                .andExpect(jsonPath("$.host.nickname").doesNotExist()));

        // 소유자도 고친다 (등록자가 아니어도)
        Map<String, Object> changed = event();
        changed.put("title", "소유자가 고침");
        edit(c.owner, eventId, 1, changed).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("소유자가 고침"));
        expectProblem(edit(member, eventId, 2, event()), 403, "FORBIDDEN");

        // 등록한 사람이 권한을 잃으면 그 사람도 못 고친다
        jdbc.update("DELETE FROM club_role_permissions WHERE permission = 'CLUB_MANAGE' AND role_id IN "
                + "(SELECT id FROM club_roles WHERE name = '행사담당')");
        expectProblem(edit(manager, eventId, 2, event()), 403, "FORBIDDEN");
        expectProblem(authed(get("/events/" + eventId), manager), 404, "EVENT_NOT_FOUND");
    }

    // ── 등록 ──

    @Test
    void 입력_규칙() throws Exception {
        TestTokens.Login author = login();
        expectInvalid(author, Map.of("startsAt", at(-1, 19), "endsAt", at(0, 22)));
        expectInvalid(author, Map.of("startsAt", at(1, 19), "endsAt", at(9, 19)));
        expectInvalid(author, Map.of("startsAt", instant(1, 19).plusSeconds(30).toString()));
        expectInvalid(author, Map.of("endsAt", at(1, 18)));
        expectInvalid(author, Map.of("applyMethod", "EXTERNAL"));
        expectInvalid(author, Map.of("externalUrl", "https://forms.example.com/a"));
        expectInvalid(author, Map.of("applyMethod", "ONSITE", "onsiteAlso", true));
        expectInvalid(author, Map.of("instagramUrl", "javascript:alert(1)"));
        expectInvalid(author, Map.of("genres", List.of("BREAKING", "BREAKING")));
        expectInvalid(author, Map.of("title", "줄\n바꿈"));
        expectInvalid(author, Map.of("title", "  "));

        // 7일 꼭 맞춤 · 외부 신청 + 링크는 된다
        create(author, with(Map.of("startsAt", at(1, 19), "endsAt", at(8, 19), "applyMethod", "EXTERNAL",
                "externalUrl", "https://forms.example.com/a", "genres", List.of("POPPING", "LOCKING"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.externalUrl").value("https://forms.example.com/a"))
                .andExpect(jsonPath("$.genres.length()").value(2));
    }

    @Test
    void 외부_신청_마감은_외부_신청에만_넣고_공개_뒤에는_검수_없이_바로_바뀐다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login author = login();
        expectInvalid(author, Map.of("externalClosesAt", at(1, 12)));
        Map<String, Object> body = with(Map.of("applyMethod", "EXTERNAL", "externalUrl", "https://forms.example.com/a"));
        body.put("externalClosesAt", at(2, 0));
        expectProblem(create(author, body), 400, "VALIDATION_FAILED");
        body.put("externalClosesAt", instant(1, 12).plusSeconds(30).toString());
        expectProblem(create(author, body), 400, "VALIDATION_FAILED");

        // 끝나는 시각과 같으면 된다
        body.put("externalClosesAt", at(1, 22));
        String eventId = id(create(author, body).andExpect(status().isCreated()));
        approve(admin, pending(admin)).andExpect(status().is2xxSuccessful());

        body.put("externalClosesAt", at(1, 12));
        edit(author, eventId, version(author, eventId), body).andExpect(status().isOk());
        mockMvc.perform(get("/events/" + eventId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.externalClosesAt").value(at(1, 12)));
        assertThat(count("SELECT count(*) FROM event_revisions WHERE kind = 'CHANGE'")).isZero();

        // 비우면 마감이 없어진다
        body.remove("externalClosesAt");
        edit(author, eventId, version(author, eventId), body).andExpect(status().isOk())
                .andExpect(jsonPath("$.externalClosesAt").doesNotExist());
    }

    @Test
    void 회원이_만들면_검수_대기와_관리자_알림_서비스_관리자가_만들면_바로_공개() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login admin2 = admin();
        TestTokens.Login author = login();

        String mine = id(create(admin, event()).andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.publishedAt").isNotEmpty()));
        mockMvc.perform(get("/events/" + mine)).andExpect(status().isOk())
                .andExpect(jsonPath("$.manage").doesNotExist());
        assertThat(count("SELECT count(*) FROM event_revisions")).isZero();
        // 관리자가 만들 때 다른 관리자에게도 알림이 가지 않는다 (검수가 없다)
        assertThat(count("SELECT count(*) FROM notifications")).isZero();

        create(author, event()).andExpect(status().isCreated());
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'EVENT_REVIEW_REQUESTED'")).isEqualTo(2);
        authed(get("/me/notifications"), admin2).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].body").value("새 행사 검수 요청: 행사"))
                .andExpect(jsonPath("$.items[0].target.kind").value("ADMIN_REVIEWS"))
                .andExpect(jsonPath("$.items[0].target.clubId").doesNotExist());
    }

    @Test
    void 포스터는_순서대로_바꾸고_뺀_사진은_지우며_다른_행사_포스터는_못_쓴다() throws Exception {
        TestTokens.Login author = login();
        UUID a = upload(author);
        UUID b = upload(author);
        UUID c = upload(author);
        Map<String, Object> body = with(Map.of("posterIds", List.of(a.toString(), b.toString(), c.toString())));
        String eventId = id(create(author, body).andExpect(jsonPath("$.posters.length()").value(3))
                .andExpect(jsonPath("$.posters[0].photoId").value(a.toString())));

        // 같은 사진 그대로 순서만 뒤집기
        body.put("posterIds", List.of(c.toString(), b.toString(), a.toString()));
        edit(author, eventId, 1, body).andExpect(status().isOk())
                .andExpect(jsonPath("$.posters[0].photoId").value(c.toString()))
                .andExpect(jsonPath("$.posters[2].photoId").value(a.toString()));
        // 하나 빼기 → 그 사진은 지운 표시
        body.put("posterIds", List.of(c.toString(), a.toString()));
        edit(author, eventId, 2, body).andExpect(status().isOk())
                .andExpect(jsonPath("$.posters.length()").value(2));
        assertThat(jdbc.queryForObject("SELECT status FROM photos WHERE public_id = ?", String.class, b))
                .isEqualTo("DELETED");

        // 다른 행사에 붙은 사진 · 남의 사진은 못 쓴다
        TestTokens.Login other = login();
        expectProblem(create(other, with(Map.of("posterIds", List.of(a.toString())))), 400, "PHOTO_NOT_USABLE");
        expectProblem(create(author, with(Map.of("posterIds", List.of(a.toString())))), 400, "PHOTO_NOT_USABLE");
        assertThat(count("SELECT count(*) FROM events")).isEqualTo(1);
    }

    // ── 검수 ──

    @Test
    void 승인하면_공개되고_등록자에게_알림() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login author = login();
        String eventId = id(create(author, event()));
        Review review = pending(admin);
        assertThat(review.eventId).isEqualTo(eventId);

        authed(post("/admin/reviews/" + review.id + "/approve").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + review.version + "}"), admin).andExpect(status().isNoContent());

        mockMvc.perform(get("/events/" + eventId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));
        authed(get("/me/notifications"), author).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].body").value("행사 '행사'이 공개됐어요"))
                .andExpect(jsonPath("$.items[0].target.kind").value("EVENT"))
                .andExpect(jsonPath("$.items[0].target.eventId").value(eventId));
        authed(get("/admin/reviews?status=DONE"), admin).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("APPROVED"))
                .andExpect(jsonPath("$.items[0].reviewer.nickname").isNotEmpty())
                .andExpect(jsonPath("$.items[0].reviewedAt").isNotEmpty());
        authed(get("/admin/reviews?status=PENDING"), admin).andExpect(jsonPath("$.items.length()").value(0));

        // 이미 처리한 회차 → 처리자와 함께 409
        authed(post("/admin/reviews/" + review.id + "/reject").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + review.version + ",\"reason\":\"늦게 봄\"}"), admin)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REVIEW_ALREADY_DONE"))
                .andExpect(jsonPath("$.result").value("APPROVED"))
                .andExpect(jsonPath("$.reviewer").isNotEmpty());
        expectProblem(authed(post("/admin/reviews/" + UUID.randomUUID() + "/approve")
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}"), admin), 404, "REVIEW_NOT_FOUND");
    }

    @Test
    void 반려는_사유가_필요하고_고치면_다시_검수된다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login author = login();
        String eventId = id(create(author, event()));
        Review review = pending(admin);

        expectProblem(reject(admin, review, " "), 400, "VALIDATION_FAILED");
        reject(admin, review, "날짜를 확인해 주세요").andExpect(status().isNoContent());
        authed(get("/events/" + eventId), author).andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.manage.review.status").value("REJECTED"))
                .andExpect(jsonPath("$.manage.review.rejectReason").value("날짜를 확인해 주세요"));
        authed(get("/me/notifications"), author)
                .andExpect(jsonPath("$.items[0].body").value("행사 '행사'이 반려됐어요: 날짜를 확인해 주세요"));

        // 고치면 다시 검수 대기 + 새 회차 + 관리자 알림
        int version = version(author, eventId);
        edit(author, eventId, version, with(Map.of("title", "고친 행사"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVIEW"))
                .andExpect(jsonPath("$.manage.review.status").value("REVIEW"));
        assertThat(count("SELECT count(*) FROM event_revisions")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'EVENT_REVIEW_REQUESTED'")).isEqualTo(2);
    }

    @Test
    void 시작이_지난_반려_행사는_설명만_고쳐도_다시_낼_수_없다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login author = login();
        String eventId = id(create(author, with(Map.of("startsAt", at(1, 19), "endsAt", at(3, 19)))));
        reject(admin, pending(admin), "다시").andExpect(status().isNoContent());

        TestTokens.Login later = moveTo(at(2, 0), author);
        int version = version(later, eventId);
        expectProblem(edit(later, eventId, version,
                with(Map.of("startsAt", at(1, 19), "endsAt", at(3, 19), "description", "설명만"))),
                400, "VALIDATION_FAILED");
    }

    @Test
    void 검수_중에_고치면_관리자가_본_판으로는_승인되지_않는다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login author = login();
        String eventId = id(create(author, event()));
        Review seen = pending(admin);

        // 같은 내용으로 저장하면 판이 그대로
        edit(author, eventId, 1, event()).andExpect(status().isOk());
        assertThat(pending(admin).version).isEqualTo(seen.version);
        // 내용을 바꾸면 회차 판이 오른다
        edit(author, eventId, 2, with(Map.of("description", "계좌는 설명에"))).andExpect(status().isOk());
        expectProblem(approve(admin, seen), 409, "REVIEW_STALE");
        approve(admin, pending(admin)).andExpect(status().isNoContent());
    }

    @Test
    void 같은_판을_두_번_고치면_두번째는_거부된다() throws Exception {
        TestTokens.Login author = login();
        String eventId = id(create(author, event()));
        edit(author, eventId, 1, with(Map.of("title", "첫 수정"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.manage.version").value(2));
        expectProblem(edit(author, eventId, 1, with(Map.of("title", "옛 화면"))), 409, "EVENT_STALE");
    }

    // ── 승인된 행사 수정본 ──

    @Test
    void 승인된_행사는_설명은_바로_고치고_일시는_수정본_검수를_거친다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login author = login();
        String eventId = id(create(author, event()));
        approve(admin, pending(admin)).andExpect(status().isNoContent());

        // 설명만: 바로 반영, 회차 없음
        int version = version(author, eventId);
        edit(author, eventId, version, with(Map.of("description", "라인업 공개"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value("라인업 공개"))
                .andExpect(jsonPath("$.manage.review.kind").value("NEW"));
        assertThat(count("SELECT count(*) FROM event_revisions")).isEqualTo(1);

        // 일시 바꿈: 공개본은 그대로, 수정 화면 값은 수정본, 관리자 알림
        Map<String, Object> moved = with(Map.of("description", "라인업 공개", "startsAt", at(2, 19), "endsAt", at(2, 22)));
        edit(author, eventId, version + 1, moved).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.startsAt").value(at(1, 19)))
                .andExpect(jsonPath("$.manage.form.startsAt").value(at(2, 19)))
                .andExpect(jsonPath("$.manage.review.kind").value("CHANGE"))
                .andExpect(jsonPath("$.manage.review.status").value("REVIEW"));
        mockMvc.perform(get("/events/" + eventId)).andExpect(jsonPath("$.startsAt").value(at(1, 19)));
        authed(get("/me/notifications"), admin)
                .andExpect(jsonPath("$.items[0].body").value("행사 수정 검수 요청: 행사"));
        authed(get("/admin/reviews?status=PENDING"), admin)
                .andExpect(jsonPath("$.items[0].kind").value("CHANGE"))
                .andExpect(jsonPath("$.items[0].change.before.startsAt").value(at(1, 19)))
                .andExpect(jsonPath("$.items[0].change.after.startsAt").value(at(2, 19)));
        Review first = pending(admin);

        // 다시 고치면 같은 회차의 판이 오르고 알림은 다시 안 감
        Map<String, Object> movedAgain = with(Map.of("startsAt", at(3, 19), "endsAt", at(3, 22)));
        edit(author, eventId, version + 2, movedAgain).andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM event_revisions")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'EVENT_REVIEW_REQUESTED'")).isEqualTo(2);
        expectProblem(approve(admin, first), 409, "REVIEW_STALE");

        approve(admin, pending(admin)).andExpect(status().isNoContent());
        mockMvc.perform(get("/events/" + eventId)).andExpect(jsonPath("$.startsAt").value(at(3, 19)))
                .andExpect(jsonPath("$.description").doesNotExist());
        authed(get("/me/notifications"), author)
                .andExpect(jsonPath("$.items[0].body").value("행사 '행사' 수정이 반영됐어요"));
        authed(get("/admin/reviews?status=DONE"), admin)
                .andExpect(jsonPath("$.items[0].kind").value("CHANGE"))
                .andExpect(jsonPath("$.items[0].change").doesNotExist());
    }

    @Test
    void 수정본을_되돌리면_닫히고_반려하면_공개본은_그대로() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login author = login();
        String eventId = id(create(author, event()));
        approve(admin, pending(admin)).andExpect(status().isNoContent());

        edit(author, eventId, version(author, eventId), with(Map.of("placeName", "다른 연습실")))
                .andExpect(status().isOk());
        Review change = pending(admin);
        // 공개본 값으로 다시 저장 → 수정본 되돌림
        edit(author, eventId, version(author, eventId), event()).andExpect(status().isOk())
                .andExpect(jsonPath("$.manage.review.status").value("WITHDRAWN"))
                .andExpect(jsonPath("$.manage.form.placeName").value("연습실"));
        approve(admin, change).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REVIEW_ALREADY_DONE"))
                .andExpect(jsonPath("$.result").value("WITHDRAWN"));

        edit(author, eventId, version(author, eventId), with(Map.of("placeName", "또 다른 연습실")))
                .andExpect(status().isOk());
        reject(admin, pending(admin), "장소 확인").andExpect(status().isNoContent());
        mockMvc.perform(get("/events/" + eventId)).andExpect(jsonPath("$.placeName").value("연습실"));
        authed(get("/events/" + eventId), author).andExpect(jsonPath("$.manage.form.placeName").value("연습실"));
        authed(get("/me/notifications"), author)
                .andExpect(jsonPath("$.items[0].body").value("행사 '행사' 수정이 반려됐어요: 장소 확인"));
    }

    @Test
    void 서비스_관리자가_관리하는_행사는_바로_반영하고_대기_수정본을_닫는다() throws Exception {
        Club c = club();
        jdbc.update("INSERT INTO service_admins (user_id) SELECT id FROM users WHERE public_id = ?",
                c.owner.userPublicId());
        TestTokens.Login manager = c.joinWithRole("행사담당", "CLUB_MANAGE");
        String eventId = id(create(manager, event(), c.id));
        approve(c.owner, pending(c.owner)).andExpect(status().isNoContent());

        // 운영진이 낸 수정본이 대기 중일 때 관리자(소유자)가 수정 화면 값 그대로 저장
        edit(manager, eventId, version(manager, eventId), with(Map.of("startsAt", at(2, 19), "endsAt", at(2, 22))))
                .andExpect(status().isOk());
        Review change = pending(c.owner);
        edit(c.owner, eventId, version(c.owner, eventId),
                with(Map.of("startsAt", at(2, 19), "endsAt", at(2, 22), "description", "관리자가 고침")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.startsAt").value(at(2, 19)))
                .andExpect(jsonPath("$.manage.review.status").value("WITHDRAWN"));
        approve(c.owner, change).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REVIEW_ALREADY_DONE"));
        assertThat(count("SELECT count(*) FROM event_revisions WHERE status = 'REVIEW'")).isZero();
    }

    // ── 취소 · 지우기 · 목록 ──

    @Test
    void 공개된_행사만_취소하고_취소한_행사는_고칠_수_없다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login author = login();
        String eventId = id(create(author, event()));
        expectProblem(authed(post("/events/" + eventId + "/cancel"), author), 409, "EVENT_NOT_PUBLISHED");
        approve(admin, pending(admin)).andExpect(status().isNoContent());
        expectProblem(authed(post("/events/" + eventId + "/cancel"), login()), 403, "FORBIDDEN");

        // 대기 수정본이 있으면 취소할 때 닫힌다
        edit(author, eventId, version(author, eventId), with(Map.of("placeName", "다른 곳"))).andExpect(status().isOk());
        authed(post("/events/" + eventId + "/cancel"), author).andExpect(status().isNoContent());
        mockMvc.perform(get("/events/" + eventId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELED"))
                .andExpect(jsonPath("$.canceledAt").isNotEmpty());
        assertThat(count("SELECT count(*) FROM event_revisions WHERE status = 'WITHDRAWN'")).isEqualTo(1);
        expectProblem(authed(post("/events/" + eventId + "/cancel"), author), 409, "EVENT_CANCELED");
        expectProblem(edit(author, eventId, version(author, eventId), event()), 409, "EVENT_CANCELED");

        String ended = id(create(admin, event()));
        TestTokens.Login later = moveTo(at(2, 0), admin);
        expectProblem(authed(post("/events/" + ended + "/cancel"), later), 409, "EVENT_ENDED");
    }

    @Test
    void 지우면_안_보이고_대기_회차는_닫히며_포스터는_지운_사진이_된다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login author = login();
        UUID poster = upload(author);
        String eventId = id(create(author, with(Map.of("posterIds", List.of(poster.toString())))));
        expectProblem(authed(delete("/events/" + eventId), login()), 403, "FORBIDDEN");

        authed(delete("/events/" + eventId), author).andExpect(status().isNoContent());
        expectProblem(authed(get("/events/" + eventId), author), 404, "EVENT_NOT_FOUND");
        expectProblem(authed(delete("/events/" + eventId), author), 404, "EVENT_NOT_FOUND");
        assertThat(jdbc.queryForObject("SELECT status FROM event_revisions", String.class)).isEqualTo("WITHDRAWN");
        assertThat(jdbc.queryForObject("SELECT status FROM photos WHERE public_id = ?", String.class, poster))
                .isEqualTo("DELETED");
        authed(get("/admin/reviews?status=PENDING"), admin).andExpect(jsonPath("$.items.length()").value(0));
        // 지운 행사의 검수 요청 알림은 이동할 곳이 없다
        authed(get("/me/notifications"), admin).andExpect(jsonPath("$.items[0].target").doesNotExist());
    }

    @Test
    void 내가_연_행사와_동아리_행사_목록() throws Exception {
        Club c = club();
        TestTokens.Login member = c.join("멤버");
        TestTokens.Login author = c.joinWithRole("행사담당", "CLUB_MANAGE");
        create(author, with(Map.of("title", "모레", "startsAt", at(2, 19), "endsAt", at(2, 22))));
        create(author, with(Map.of("title", "내일")));
        String gone = id(create(author, with(Map.of("title", "지움"))));
        authed(delete("/events/" + gone), author).andExpect(status().isNoContent());
        create(author, with(Map.of("title", "동아리 행사")), c.id);

        authed(get("/me/events/hosted"), author).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].title").value("내일"))
                .andExpect(jsonPath("$.items[0].status").value("REVIEW"))
                .andExpect(jsonPath("$.items[0].review.kind").value("NEW"));
        authed(get("/me/events/hosted?when=PAST"), author).andExpect(jsonPath("$.items.length()").value(0));
        authed(get("/clubs/" + c.id + "/events"), c.owner).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].title").value("동아리 행사"));
        expectProblem(authed(get("/clubs/" + c.id + "/events"), member), 403, "FORBIDDEN");

        TestTokens.Login later = moveTo(at(5, 0), author);
        authed(get("/me/events/hosted?when=PAST"), later)
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].title").value("모레"));
    }

    @Test
    void 끝난_행사는_승인하지도_고치지도_않는다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login author = login();
        String eventId = id(create(author, event()));
        Review review = pending(admin);
        TestTokens.Login later = moveTo(at(2, 0), admin);
        expectProblem(approve(later, review), 409, "EVENT_ENDED");
        authed(get("/admin/reviews?status=PENDING"), later).andExpect(jsonPath("$.items[0].ended").value(true));
        TestTokens.Login authorLater = testTokens.again(author, ClientType.APP);
        expectProblem(edit(authorLater, eventId, 1, event()), 409, "EVENT_ENDED");
    }

    @Test
    void 검수_목록은_대기는_오래된_순으로_커서를_넘긴다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login author = login();
        for (int i = 0; i < 21; i++) {
            create(author, with(Map.of("title", "행사" + i))).andExpect(status().isCreated());
        }
        String page = authed(get("/admin/reviews?status=PENDING"), admin).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(20))
                .andExpect(jsonPath("$.items[0].event.title").value("행사0"))
                .andExpect(jsonPath("$.items[0].ended").value(false))
                .andReturn().getResponse().getContentAsString();
        String cursor = JsonPath.read(page, "$.nextCursor");
        authed(get("/admin/reviews?status=PENDING&cursor=" + cursor), admin)
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].event.title").value("행사20"))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
    }

    // ── 도우미 ──

    /** 기본 행사: 내일 서울 19~22시, 앱 안 신청 */
    private static Map<String, Object> event() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("kind", "BATTLE");
        body.put("title", "행사");
        body.put("startsAt", at(1, 19));
        body.put("endsAt", at(1, 22));
        body.put("region", "SEOUL");
        body.put("placeName", "연습실");
        body.put("address", "서울 마포구 어딘가 1");
        body.put("paid", false);
        body.put("applyMethod", "IN_APP");
        return body;
    }

    private static Map<String, Object> with(Map<String, Object> overrides) {
        Map<String, Object> body = event();
        body.putAll(overrides);
        return body;
    }

    private void expectInvalid(TestTokens.Login login, Map<String, Object> overrides) throws Exception {
        expectProblem(create(login, with(overrides)), 400, "VALIDATION_FAILED");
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

    private ResultActions edit(TestTokens.Login login, String eventId, int version, Map<String, Object> event)
            throws Exception {
        return authed(put("/events/" + eventId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + version + ",\"event\":" + json(event) + "}"), login);
    }

    private int version(TestTokens.Login login, String eventId) throws Exception {
        return JsonPath.read(authed(get("/events/" + eventId), login).andReturn().getResponse().getContentAsString(),
                "$.manage.version");
    }

    record Review(String id, int version, String eventId) {
    }

    private Review pending(TestTokens.Login admin) throws Exception {
        String page = authed(get("/admin/reviews?status=PENDING"), admin).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return new Review(JsonPath.read(page, "$.items[0].reviewId"), JsonPath.read(page, "$.items[0].version"),
                JsonPath.read(page, "$.items[0].event.eventId"));
    }

    private ResultActions approve(TestTokens.Login admin, Review review) throws Exception {
        return authed(post("/admin/reviews/" + review.id + "/approve").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + review.version + "}"), admin);
    }

    private ResultActions reject(TestTokens.Login admin, Review review, String reason) throws Exception {
        return authed(post("/admin/reviews/" + review.id + "/reject").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + review.version + ",\"reason\":\"" + reason + "\"}"), admin);
    }

    private UUID upload(TestTokens.Login login) {
        return photoService.upload(userId(login), PhotoPurpose.EVENT, TestImages.jpeg(40, 20));
    }

    static String json(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Map<?, ?> map) {
            return map.entrySet().stream()
                    .map(e -> "\"" + e.getKey() + "\":" + json(e.getValue()))
                    .collect(Collectors.joining(",", "{", "}"));
        }
        if (value instanceof List<?> list) {
            return list.stream().map(EventApiTest::json).collect(Collectors.joining(",", "[", "]"));
        }
        if (value instanceof Boolean || value instanceof Number) {
            return value.toString();
        }
        return "\"" + value.toString().replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    /** 시계 기준 날짜에서 {@code days}일 뒤 서울 {@code hour}시 (ISO 문자열) */
    static String at(int days, int hour) {
        return instant(days, hour).toString();
    }

    static Instant instant(int days, int hour) {
        return SceneTime.startOf(TODAY.plusDays(days)).plusSeconds(hour * 3600L);
    }

    /** 시계를 옮긴다. Access 토큰(30분)이 만료되므로 다시 로그인한다 */
    private TestTokens.Login moveTo(String at, TestTokens.Login login) {
        clock.advance(Duration.between(clock.instant(), Instant.parse(at)));
        return testTokens.again(login, ClientType.APP);
    }

    private Club club() throws Exception {
        TestTokens.Login owner = login();
        String name = "크루" + UUID.randomUUID().toString().substring(0, 6);
        String location = authed(post("/clubs").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"CREW\",\"name\":\"" + name + "\",\"region\":\"SEOUL\"}"), owner)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        return new Club(location.substring("/clubs/".length()), name, owner);
    }

    final class Club {
        final String id;
        final String name;
        final TestTokens.Login owner;

        Club(String id, String name, TestTokens.Login owner) {
            this.id = id;
            this.name = name;
            this.owner = owner;
        }

        TestTokens.Login join(String roleName) {
            TestTokens.Login login = login();
            jdbc.update("""
                    INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                    SELECT c.id, ?, 'ACTIVE', r.id, now() FROM clubs c JOIN club_roles r ON r.club_id = c.id
                    WHERE c.public_id = ?::uuid AND r.name = ?
                    """, userId(login), id, roleName);
            return login;
        }

        TestTokens.Login joinWithRole(String roleName, String permission) {
            jdbc.update("INSERT INTO club_roles (club_id, name) SELECT id, ? FROM clubs WHERE public_id = ?::uuid",
                    roleName, id);
            jdbc.update("""
                    INSERT INTO club_role_permissions (role_id, permission)
                    SELECT r.id, ? FROM club_roles r JOIN clubs c ON c.id = r.club_id
                    WHERE c.public_id = ?::uuid AND r.name = ?
                    """, permission, id, roleName);
            return join(roleName);
        }
    }

    /** 서비스 관리자 (운영 절차와 같은 한 줄) */
    private TestTokens.Login admin() {
        TestTokens.Login login = login();
        jdbc.update("INSERT INTO service_admins (user_id) SELECT id FROM users WHERE public_id = ?",
                login.userPublicId());
        return login;
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.eventId");
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private TestTokens.Login login() {
        return testTokens.login(UserStatus.ACTIVE, ClientType.APP);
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
