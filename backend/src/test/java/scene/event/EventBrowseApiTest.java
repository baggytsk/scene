package scene.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.Duration;
import java.time.LocalDate;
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
import org.springframework.dao.DataIntegrityViolationException;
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

/** 행사 목록 · 캘린더 · 좋아요 · 댓글 (FN-69 · FN-26). 행사는 서비스 관리자가 만들어 바로 공개한다 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class,
        InMemoryPhotoStorage.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class EventBrowseApiTest {

    @Autowired
    EventDeadlineJob deadlines;

    @Autowired
    MutableClock clock;

    static final LocalDate TODAY = SceneTime.date(MutableClock.BASE);

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TestTokens testTokens;

    // ── 목록 · 캘린더 ──

    @Test
    void 기간과_겹치는_공개_행사만_시작순으로_다음_창_날짜와_함께() throws Exception {
        TestTokens.Login admin = admin();
        String a = publish(admin, event("BATTLE", "A", at(1, 19), at(1, 22), "LOCKING"));
        String c = publish(admin, event("WORKSHOP", "C", at(2, 20), at(4, 0), "POPPING"));
        String f = publish(admin, event("PARTY", "F", at(2, 21), at(2, 23)));
        String b = publish(admin, event("JAM", "B", at(3, 22), at(4, 2)));
        publish(admin, event("BATTLE", "E", at(10, 19), at(10, 22)));
        authed(post("/events/" + f + "/cancel"), admin).andExpect(status().isNoContent());
        // 검수 대기 · 지운 행사는 안 나온다
        create(login(), event("BATTLE", "검수 대기", at(2, 19), at(2, 20))).andExpect(status().isCreated());
        String gone = publish(admin, event("BATTLE", "지움", at(2, 19), at(2, 20)));
        authed(delete("/events/" + gone), admin).andExpect(status().isNoContent());

        mockMvc.perform(get("/events?from=" + day(1) + "&to=" + day(4))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(a, c, f, b)))
                .andExpect(jsonPath("$.items[2].status").value("CANCELED"))
                .andExpect(jsonPath("$.items[0].genres[0]").value("LOCKING"))
                .andExpect(jsonPath("$.items[0].host.nickname").isNotEmpty())
                .andExpect(jsonPath("$.truncated").value(false))
                .andExpect(jsonPath("$.nextDate").value(day(10)))
                // 창 뒤의 행사까지 센다
                .andExpect(jsonPath("$.total").value(5));
        // 앞 창에서 시작해 걸친 행사는 나오고, 끝이 창 시작(0시)과 같은 행사는 빠진다
        mockMvc.perform(get("/events?from=" + day(4) + "&to=" + day(5)))
                .andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(b)));
        // 형태끼리는 '또는', 형태와 장르는 '그리고'
        mockMvc.perform(get("/events?from=" + day(1) + "&to=" + day(5) + "&kind=BATTLE&kind=JAM"))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(a, b)));
        mockMvc.perform(get("/events?from=" + day(1) + "&to=" + day(5) + "&kind=BATTLE&genre=LOCKING&genre=HIPHOP"))
                .andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(a)));
        // 다음 창도 필터를 따른다 · 뒤에 없으면 비움
        mockMvc.perform(get("/events?from=" + day(1) + "&to=" + day(5) + "&kind=JAM"))
                .andExpect(jsonPath("$.nextDate").doesNotExist());
        mockMvc.perform(get("/events?from=" + day(11) + "&to=" + day(12)))
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.nextDate").doesNotExist());

        mockMvc.perform(get("/events?from=" + day(1) + "&to=" + day(44))).andExpect(status().isBadRequest());
        mockMvc.perform(get("/events?from=" + day(1) + "&to=" + day(1))).andExpect(status().isBadRequest());
        mockMvc.perform(get("/events?from=" + day(1))).andExpect(status().isBadRequest());
    }

    @Test
    void 지난_행사는_끝난_공개_행사만_최근에_끝난_순으로_필터와_함께() throws Exception {
        TestTokens.Login admin = admin();
        String first = publish(admin, event("BATTLE", "먼저 끝남", at(1, 19), at(1, 22), "LOCKING"));
        String second = publish(admin, event("JAM", "나중에 끝남", at(2, 19), at(2, 22), "POPPING"));
        String canceled = publish(admin, event("BATTLE", "취소", at(1, 10), at(1, 12)));
        authed(post("/events/" + canceled + "/cancel"), admin).andExpect(status().isNoContent());
        publish(admin, event("BATTLE", "아직", at(10, 19), at(10, 22)));
        mockMvc.perform(get("/events/past")).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());

        clock.advance(Duration.ofDays(4));
        mockMvc.perform(get("/events/past")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(second, first)))
                .andExpect(jsonPath("$.truncated").value(false));
        mockMvc.perform(get("/events/past?kinds=BATTLE&genre=LOCKING"))
                .andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(first)));
    }

    @Test
    void 매주_하는_수업은_마지막_수업까지_나온다() throws Exception {
        TestTokens.Login admin = admin();
        Map<String, Object> body = event("CLASS", "매주 수업", at(1, 19), at(1, 21));
        body.put("weekly", Map.of("days", List.of(TODAY.plusDays(1).getDayOfWeek().name()), "until", day(29)));
        String weekly = publish(admin, body);
        String open = publish(admin, with(event("CLASS", "끝을 모르는 수업", at(2, 19), at(2, 21)), "weekly",
                Map.of("days", List.of(TODAY.plusDays(2).getDayOfWeek().name()))));
        // DB의 식과 자바의 식이 같다
        mockMvc.perform(get("/events/" + weekly)).andExpect(jsonPath("$.lastEndsAt").value(at(29, 21)))
                .andExpect(jsonPath("$.weekly.until").value(day(29)));
        mockMvc.perform(get("/events/" + open)).andExpect(jsonPath("$.lastEndsAt").value(at(86, 21)));
        assertThat(WeeklyClass.lastEnd(new EventFields(Instant.parse(at(2, 19)), Instant.parse(at(2, 21)), null, "", "",
                ApplyMethod.ONSITE, false, null), new WeeklyClass(List.of(TODAY.plusDays(2).getDayOfWeek()), null)))
                .isEqualTo(Instant.parse(at(86, 21)));
        mockMvc.perform(get("/events?from=" + day(20) + "&to=" + day(27)))
                .andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(weekly, open)))
                .andExpect(jsonPath("$.items[0].weekly.days.length()").value(1))
                .andExpect(jsonPath("$.total").value(2));
        mockMvc.perform(get("/events?from=" + day(30) + "&to=" + day(40)))
                .andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(open)));

        // 첫 수업 날의 요일이 있어야 하고, 배틀에는 넣지 않는다
        String other = TODAY.plusDays(3).getDayOfWeek().name();
        create(admin, with(event("CLASS", "요일 다름", at(1, 19), at(1, 21)), "weekly", Map.of("days", List.of(other))))
                .andExpect(status().isBadRequest());
        create(admin, with(event("BATTLE", "배틀", at(3, 19), at(3, 21)), "weekly", Map.of("days", List.of(other))))
                .andExpect(status().isBadRequest());
        create(admin, with(event("CLASS", "빈 요일", at(3, 19), at(3, 21)), "weekly", Map.of("days", List.of())))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 스크랩은_나만_보고_다가오는_행사와_지난_행사로_나뉜다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login me = login();
        String late = publish(admin, event("BATTLE", "늦은", at(5, 19), at(5, 22)));
        String early = publish(admin, event("PARTY", "이른", at(2, 19), at(2, 22)));
        for (String id : List.of(late, early, late)) {
            authed(put("/events/" + id + "/scrap"), me).andExpect(status().isNoContent());
        }
        authed(get("/me/scraps"), me).andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(early, late)));
        authed(get("/me/scraps?when=PAST"), me).andExpect(jsonPath("$.items").isEmpty());
        authed(get("/me/scraps"), admin).andExpect(jsonPath("$.items").isEmpty());
        authed(get("/events/" + late), me).andExpect(jsonPath("$.scrappedByMe").value(true));
        mockMvc.perform(get("/events/" + late)).andExpect(jsonPath("$.scrappedByMe").value(false));
        mockMvc.perform(get("/me/scraps")).andExpect(status().isUnauthorized());

        // 취소된 행사는 새로 스크랩할 수 없지만 있던 것은 남고 뺄 수 있다
        authed(post("/events/" + late + "/cancel"), admin).andExpect(status().isNoContent());
        authed(put("/events/" + late + "/scrap"), admin).andExpect(status().isConflict());
        authed(get("/me/scraps"), me).andExpect(jsonPath("$.items.length()").value(2));
        authed(delete("/events/" + late + "/scrap"), me).andExpect(status().isNoContent());
        authed(get("/me/scraps"), me).andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(early)));
    }

    @Test
    void 마감_알림은_켠_사람에게_한_번만_가고_마감이_바뀌면_다시_간다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login on = login();
        TestTokens.Login off = login();
        TestTokens.Login applied = login();
        TestTokens.Login late = login();
        TestTokens.Login leaving = login();
        for (TestTokens.Login u : List.of(on, applied, late, leaving)) {
            deadlineAlert(u);
        }
        String soon = publish(admin, external("곧 마감", at(5, 19), at(5, 22)));
        String unwritten = publish(admin, external("마감 모름", at(1, 1), at(1, 3)));
        String noted = publish(admin, external("마감이라고 적힘", at(5, 19), at(5, 22)));
        String canceled = publish(admin, external("취소", at(5, 19), at(5, 22)));
        Instant closesAt = clock.instant().plus(Duration.ofHours(30));
        closesAt(closesAt, soon, noted, canceled);
        jdbc.update("UPDATE events SET external_closes_at = NULL WHERE public_id = ?", UUID.fromString(unwritten));
        jdbc.update("UPDATE events SET host_name = '주최', source_checked_on = CURRENT_DATE, "
                + "source_details = '{\"applyVia\": [\"구글폼\"], \"closed\": true}' WHERE public_id = ?", UUID.fromString(noted));
        for (String e : List.of(soon, unwritten, noted, canceled)) {
            scrap(e, on);
        }
        for (TestTokens.Login u : List.of(off, applied, leaving)) {
            scrap(soon, u);
        }
        authed(put("/events/" + soon + "/applied-mark"), applied).andExpect(status().isNoContent());
        jdbc.update("UPDATE users SET status = 'WITHDRAWAL_PENDING', withdrawal_requested_at = now() WHERE public_id = ?",
                leaving.userPublicId());
        jdbc.update("UPDATE events SET status = 'CANCELED', canceled_at = now() WHERE public_id = ?", UUID.fromString(canceled));

        // 24시간보다 많이 남았다
        assertThat(deadlines.notifyClosing()).isZero();

        // 24시간 안. 그 뒤에 스크랩한 사람은 이미 마감을 보고 있다
        clock.advance(Duration.ofHours(7));
        scrap(soon, late);
        assertThat(deadlines.notifyClosing()).isEqualTo(1);
        clock.advance(Duration.ofHours(1));
        deadlines.notifyClosing();
        assertThat(deadlineReceivers()).containsExactly(on.userPublicId());
        authed(get("/me/notifications"), testTokens.again(on, scene.auth.ClientType.APP))
                .andExpect(jsonPath("$.items[0].body").value("스크랩한 '곧 마감' 신청 마감이 다가왔어요"))
                .andExpect(jsonPath("$.items[0].target.eventId").value(soon));

        // 마감이 미뤄지면 그 24시간 전에 새로 한 번
        closesAt(closesAt.plus(Duration.ofDays(2)), soon);
        assertThat(deadlines.notifyClosing()).isZero();
        clock.advance(Duration.ofDays(2));
        deadlines.notifyClosing();
        assertThat(deadlineReceivers()).containsExactlyInAnyOrder(on.userPublicId(), on.userPublicId(), late.userPublicId());

        // 마감이 지나면 보내지 않는다
        jdbc.update("DELETE FROM notifications");
        clock.advance(Duration.ofDays(1));
        assertThat(deadlines.notifyClosing()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications", Long.class)).isZero();
    }

    @Test
    void 앱_신청은_적힌_마감이_있을_때만_마감_알림이_간다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login me = login();
        deadlineAlert(me);
        String written = publish(admin, event("PARTY", "마감 적음", at(5, 19), at(5, 22)));
        String startsSoon = publish(admin, event("PARTY", "안 적음", at(1, 1), at(1, 3)));
        String startsFirst = publish(admin, event("PARTY", "시작이 마감보다 이름", at(5, 19), at(5, 22)));
        String started = publish(admin, event("PARTY", "이미 시작함", at(5, 19), at(5, 22)));
        String full = publish(admin, event("PARTY", "모두 참", at(5, 19), at(5, 22)));
        String noTicket = publish(admin, event("PARTY", "종류 없음", at(5, 19), at(5, 22)));
        for (String e : List.of(written, startsSoon, startsFirst, started, full, noTicket)) {
            jdbc.update("INSERT INTO event_application_forms (event_id, closes_at, collect_contact, collect_affiliation, questions) "
                    + "SELECT id, ?, false, false, '[]' FROM events WHERE public_id = ?",
                    e.equals(startsSoon) ? null : java.sql.Timestamp.from(clock.instant().plus(Duration.ofHours(e.equals(startsFirst) ? 40 : 25))),
                    UUID.fromString(e));
            if (!e.equals(noTicket)) {
                jdbc.update("INSERT INTO event_ticket_types (event_id, position, name, price, capacity, applied_count) "
                        + "SELECT id, 0, '일반', 0, 1, ? FROM events WHERE public_id = ?", e.equals(full) ? 1 : 0, UUID.fromString(e));
            }
            scrap(e, me);
        }
        startsAt(clock.instant().plus(Duration.ofHours(20)), startsFirst);
        startsAt(clock.instant().plus(Duration.ofHours(1)), started);
        clock.advance(Duration.ofHours(2));
        assertThat(deadlines.notifyClosing()).isEqualTo(1);
        authed(get("/me/notifications"), testTokens.again(me, scene.auth.ClientType.APP)).andExpect(jsonPath("$.items[*].target.eventId").value(Matchers.contains(written)));
    }

    @Test
    void 매주_하는_수업은_마지막_수업이_끝나면_마감_알림이_가지_않는다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login me = login();
        deadlineAlert(me);
        String going = publish(admin, external("아직 하는 수업", at(1, 19), at(1, 21)));
        String over = publish(admin, external("끝난 수업", at(1, 19), at(1, 21)));
        for (String e : List.of(going, over)) {
            jdbc.update("UPDATE events SET kind = 'CLASS', kinds = '{CLASS}', weekly_days = '{MONDAY,WEDNESDAY}', weekly_until = "
                    + "(starts_at AT TIME ZONE 'Asia/Seoul')::date + ? WHERE public_id = ?", e.equals(going) ? 21 : 7, UUID.fromString(e));
            scrap(e, me);
        }
        clock.advance(Duration.ofDays(12));
        closesAt(clock.instant().plus(Duration.ofHours(20)), going, over);
        assertThat(deadlines.notifyClosing()).isEqualTo(1);
        authed(get("/me/notifications"), testTokens.again(me, scene.auth.ClientType.APP)).andExpect(jsonPath("$.items[*].target.eventId").value(Matchers.contains(going)));
    }

    /** 시작이 앞당겨져 적힌 마감보다 이른 행사 */
    private void startsAt(Instant startsAt, String eventId) {
        jdbc.update("UPDATE events SET starts_at = ? WHERE public_id = ?", java.sql.Timestamp.from(startsAt), UUID.fromString(eventId));
    }

    private void deadlineAlert(TestTokens.Login login) {
        jdbc.update("INSERT INTO notification_choices (user_id, category, enabled, agreed_at) "
                + "SELECT id, 'SCRAP_DEADLINE', true, now() FROM users WHERE public_id = ?", login.userPublicId());
    }

    /** 스크랩 시각은 DB 시계라 시험 시계로 맞춘다 */
    private void scrap(String eventId, TestTokens.Login login) throws Exception {
        authed(put("/events/" + eventId + "/scrap"), testTokens.again(login, scene.auth.ClientType.APP)).andExpect(status().isNoContent());
        jdbc.update("UPDATE event_scraps s SET created_at = ? FROM events e, users u WHERE e.id = s.event_id AND u.id = s.user_id "
                + "AND e.public_id = ? AND u.public_id = ?", java.sql.Timestamp.from(clock.instant()), UUID.fromString(eventId),
                login.userPublicId());
    }

    private void closesAt(Instant when, String... events) {
        for (String e : events) {
            jdbc.update("UPDATE events SET external_closes_at = ? WHERE public_id = ?", java.sql.Timestamp.from(when),
                    UUID.fromString(e));
        }
    }

    private List<UUID> deadlineReceivers() {
        return jdbc.queryForList("SELECT u.public_id FROM notifications n JOIN users u ON u.id = n.user_id "
                + "WHERE n.type = 'EVENT_DEADLINE'", UUID.class);
    }

    @Test
    void 내가_신청했어요는_외부_신청_행사에만_남고_나만_본다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login me = login();
        String outside = publish(admin, external("외부", at(2, 19), at(2, 22)));
        String inApp = publish(admin, event("PARTY", "앱 신청", at(3, 19), at(3, 22)));
        for (int i = 0; i < 2; i++) {
            authed(put("/events/" + outside + "/applied-mark"), me).andExpect(status().isNoContent());
        }
        expectProblem(authed(put("/events/" + inApp + "/applied-mark"), me), 409, "EVENT_NOT_EXTERNAL");
        mockMvc.perform(put("/events/" + outside + "/applied-mark")).andExpect(status().isUnauthorized());
        // '신청 없음'으로 정리한 행사와 끝난 행사에는 켤 수 없다
        String noApply = publish(admin, external("신청 없음", at(2, 19), at(2, 22)));
        jdbc.update("UPDATE events SET host_name = '주최', source_checked_on = CURRENT_DATE, "
                + "source_details = '{\"applyVia\": [\"신청 없음\"], \"closed\": false}' WHERE public_id = ?", UUID.fromString(noApply));
        expectProblem(authed(put("/events/" + noApply + "/applied-mark"), me), 409, "EVENT_NOT_EXTERNAL");
        String ended = publish(admin, external("끝남", at(2, 19), at(2, 22)));
        jdbc.update("UPDATE events SET starts_at = starts_at - interval '9 days', ends_at = ends_at - interval '9 days' WHERE public_id = ?",
                UUID.fromString(ended));
        expectProblem(authed(put("/events/" + ended + "/applied-mark"), me), 409, "EVENT_ENDED");
        mockMvc.perform(get("/me/applied-marks")).andExpect(status().isUnauthorized());

        authed(get("/me/applied-marks"), me).andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(outside)));
        authed(get("/me/applied-marks?when=PAST"), me).andExpect(jsonPath("$.items").isEmpty());
        authed(get("/events/" + outside), me).andExpect(jsonPath("$.appliedMark").value(true));
        mockMvc.perform(get("/events/" + outside)).andExpect(jsonPath("$.appliedMark").value(false));
        // 주최자에게도, 실제 신청에도 보이지 않는다
        authed(get("/me/applied-marks"), admin).andExpect(jsonPath("$.items").isEmpty());
        authed(get("/events/" + outside), admin).andExpect(jsonPath("$.appliedMark").value(false));
        authed(get("/me/applications"), me).andExpect(jsonPath("$.items").isEmpty());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_applications", Long.class)).isZero();

        // 앱 신청으로 바뀌면 숨고, 돌아오면 다시 보인다
        jdbc.update("UPDATE events SET apply_method = 'IN_APP', external_url = NULL WHERE public_id = ?", UUID.fromString(outside));
        authed(get("/me/applied-marks"), me).andExpect(jsonPath("$.items").isEmpty());
        authed(get("/events/" + outside), me).andExpect(jsonPath("$.appliedMark").value(false));
        jdbc.update("UPDATE events SET apply_method = 'EXTERNAL', external_url = 'https://forms.example.com/a' WHERE public_id = ?",
                UUID.fromString(outside));

        // 취소된 행사는 남아 있고 끄기만 된다
        authed(post("/events/" + outside + "/cancel"), admin).andExpect(status().isNoContent());
        expectProblem(authed(put("/events/" + outside + "/applied-mark"), admin), 409, "EVENT_CANCELED");
        authed(get("/me/applied-marks"), me).andExpect(jsonPath("$.items[0].status").value("CANCELED"));
        authed(delete("/events/" + outside + "/applied-mark"), me).andExpect(status().isNoContent());
        authed(delete("/events/" + outside + "/applied-mark"), me).andExpect(status().isNoContent());
        authed(get("/me/applied-marks"), me).andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void 외부_신청_카드는_적힌_마감을_싣고_가격은_비운다() throws Exception {
        TestTokens.Login admin = admin();
        Map<String, Object> body = with(event("BATTLE", "외부", at(1, 19), at(1, 22)), "applyMethod", "EXTERNAL");
        body.put("externalUrl", "https://forms.example.com/a");
        body.put("externalClosesAt", at(1, 12));
        publish(admin, body);
        mockMvc.perform(get("/events?from=" + day(1) + "&to=" + day(4)))
                .andExpect(jsonPath("$.items[0].applyMethod").value("EXTERNAL"))
                .andExpect(jsonPath("$.items[0].closesAt").value(at(1, 12)))
                .andExpect(jsonPath("$.items[0].applyClosed").value(false))
                .andExpect(jsonPath("$.items[0].minPrice").isEmpty());
    }

    @Test
    void 지역은_여럿_고를_수_있고_다음_창도_따른다() throws Exception {
        TestTokens.Login admin = admin();
        publish(admin, event("BATTLE", "서울", at(1, 19), at(1, 22)));
        String busan = publish(admin, with(event("BATTLE", "부산", at(1, 20), at(1, 22)), "region", "BUSAN"));
        String jeju = publish(admin, with(event("JAM", "제주", at(2, 20), at(2, 22)), "region", "JEJU"));
        publish(admin, with(event("JAM", "제주 뒤", at(9, 20), at(9, 22)), "region", "JEJU"));

        String window = "/events?from=" + day(1) + "&to=" + day(4);
        mockMvc.perform(get(window + "&region=BUSAN&region=JEJU"))
                .andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(busan, jeju)))
                .andExpect(jsonPath("$.nextDate").value(day(9)));
        mockMvc.perform(get(window + "&region=JEJU&kind=BATTLE"))
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.nextDate").doesNotExist());
        mockMvc.perform(get(window + "&region=MARS")).andExpect(status().isBadRequest());
    }

    @Test
    void 검색은_안_끝난_공개_행사의_제목_장소_주소_주최_동아리에서_낱말을_모두_찾는다() throws Exception {
        TestTokens.Login admin = admin();
        Club club = club(admin);
        jdbc.update("UPDATE clubs SET name = '포즈' WHERE public_id = ?", UUID.fromString(club.id));
        // 오래 뒤 행사도 기간 없이 찾는다
        String far = publish(admin, event("BATTLE", "Locking 50% 배틀", at(200, 19), at(200, 22)));
        String near = publish(admin, with(event("JAM", "locking 잼", at(1, 19), at(1, 22)), "address", "부산 해운대구 1"));
        String hosted = publish(admin, event("PARTY", "연말 파티", at(3, 19), at(3, 22)), club.id);
        String past = publish(admin, event("JAM", "locking 지남", at(1, 10), at(1, 11)));
        jdbc.update("UPDATE events SET starts_at = starts_at - interval '9 days', ends_at = ends_at - interval '9 days' "
                + "WHERE public_id = ?", UUID.fromString(past));
        create(login(), event("BATTLE", "locking 검수 대기", at(2, 19), at(2, 20))).andExpect(status().isCreated());
        String gone = publish(admin, event("BATTLE", "locking 지움", at(2, 19), at(2, 20)));
        authed(delete("/events/" + gone), admin).andExpect(status().isNoContent());

        search("LOCKING").andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(near, far)))
                .andExpect(jsonPath("$.truncated").value(false));
        search("부산  locking").andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(near)));
        search("포즈").andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(hosted)));
        // %는 글자 그대로
        search("50%").andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(far)));
        search("5%배틀").andExpect(jsonPath("$.items").isEmpty());

        mockMvc.perform(get("/events/search").param("q", "  ")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/events/search").param("q", "가".repeat(51))).andExpect(status().isBadRequest());
        mockMvc.perform(get("/events/search")).andExpect(status().isBadRequest());
    }

    @Test
    void 검색은_장르_형태_지역의_이름으로도_찾고_올장르는_어느_장르에도_나온다() throws Exception {
        TestTokens.Login admin = admin();
        String locking = publish(admin, event("BATTLE", "후즈리얼", at(1, 19), at(1, 22), "LOCKING"));
        String open = publish(admin, with(event("WORKSHOP", "오픈 스타일", at(2, 19), at(2, 22), "ALL"), "region", "BUSAN"));
        String popping = publish(admin, event("PARTY", "팝 나이트", at(3, 19), at(3, 22), "POPPING"));
        String closed = publish(admin, event("BATTLE", "마감됨", at(4, 19), at(4, 22), "LOCKING"));
        jdbc.update("UPDATE events SET apply_method = 'EXTERNAL', external_url = 'https://example.com', external_closes_at = ? "
                + "WHERE public_id = ?", java.sql.Timestamp.from(MutableClock.BASE.minusSeconds(60)), UUID.fromString(closed));
        create(login(), event("BATTLE", "검수 대기", at(2, 19), at(2, 20), "LOCKING")).andExpect(status().isCreated());

        search("락킹").andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(locking, open, closed)));
        search("locking").andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(locking, open, closed)));
        search("워크샵").andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(open)));
        search("부산 락킹").andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(open)));
        search("락킹 후즈").andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(locking)));
        search("파티 팝핑").andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(popping)));
        // 한 글자는 이름표에서 찾지 않는다
        search("락").andExpect(jsonPath("$.items").isEmpty());
    }

    private ResultActions search(String q) throws Exception {
        return mockMvc.perform(get("/events/search").param("q", q)).andExpect(status().isOk());
    }

    private static Map<String, Object> with(Map<String, Object> event, String key, Object value) {
        event.put(key, value);
        return event;
    }

    @Test
    void 신청_마감이_지난_행사는_같은_날의_뒤에_보이고_끝난_행사는_지난날부터_볼_때만_나온다() throws Exception {
        TestTokens.Login admin = admin();
        String ended = publish(admin, external("지난 배틀", at(1, 19), at(1, 22)));
        String closed = publish(admin, external("마감된 배틀", at(2, 13), at(2, 16)));
        String open = publish(admin, external("같은 날 배틀", at(2, 19), at(2, 22)));
        String later = publish(admin, external("다음 날 배틀", at(3, 10), at(3, 12)));
        jdbc.update("UPDATE events SET external_closes_at = NULL");
        jdbc.update("UPDATE events SET external_closes_at = ? WHERE public_id IN (?, ?)",
                java.sql.Timestamp.from(MutableClock.BASE.minusSeconds(60)), UUID.fromString(ended), UUID.fromString(closed));
        jdbc.update("UPDATE events SET starts_at = starts_at - interval '6 days', ends_at = ends_at - interval '6 days' WHERE public_id = ?",
                UUID.fromString(ended));
        LocalDate today = SceneTime.date(MutableClock.BASE);

        window(today).andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(open, closed, later)))
                .andExpect(jsonPath("$.items[1].applyClosed").value(true)).andExpect(jsonPath("$.total").value(3));
        search("배틀").andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(open, closed, later)));
        window(today.minusDays(14)).andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(ended, open, closed, later)));

        // 사전 신청이 끝났어도 현장에서 살 수 있으면 시각 순서 그대로
        jdbc.update("UPDATE events SET onsite_also = true WHERE public_id = ?", UUID.fromString(closed));
        window(today).andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(closed, open, later)))
                .andExpect(jsonPath("$.items[0].applyClosed").value(true));
        search("배틀").andExpect(jsonPath("$.items[*].eventId").value(Matchers.contains(closed, open, later)));
    }

    private ResultActions window(LocalDate from) throws Exception {
        return mockMvc.perform(get("/events").param("from", from.toString()).param("to", from.plusDays(42).toString()))
                .andExpect(status().isOk());
    }

    @Test
    void 행사_길이_7일은_DB도_지킨다() {
        login();
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO events (created_by_user_id, status, kind, title, starts_at, ends_at, region, place_name,
                                    address, paid, apply_method, published_at)
                SELECT id, 'PUBLISHED', 'JAM', '길다', now(), now() + interval '169 hours', 'SEOUL', '곳', '주소',
                       false, 'ONSITE', now() FROM users LIMIT 1
                """, new Object[0])).isInstanceOf(DataIntegrityViolationException.class);
    }

    // ── 좋아요 ──

    @Test
    void 좋아요는_멱등이고_상세에_수와_내_좋아요가_보이며_취소된_행사엔_새로_못_누른다() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login fan = login();
        String eventId = publish(admin, event("BATTLE", "행사", at(1, 19), at(1, 22)));

        authed(put("/events/" + eventId + "/like"), fan).andExpect(status().isNoContent());
        authed(put("/events/" + eventId + "/like"), fan).andExpect(status().isNoContent());
        authed(get("/events/" + eventId), fan)
                .andExpect(jsonPath("$.likeCount").value(1))
                .andExpect(jsonPath("$.likedByMe").value(true))
                .andExpect(jsonPath("$.commentCount").value(0));
        mockMvc.perform(get("/events/" + eventId))
                .andExpect(jsonPath("$.likeCount").value(1))
                .andExpect(jsonPath("$.likedByMe").value(false));
        mockMvc.perform(put("/events/" + eventId + "/like")).andExpect(status().isUnauthorized());

        authed(post("/events/" + eventId + "/cancel"), admin).andExpect(status().isNoContent());
        expectProblem(authed(put("/events/" + eventId + "/like"), login()), 409, "EVENT_CANCELED");
        authed(delete("/events/" + eventId + "/like"), fan).andExpect(status().isNoContent());
        mockMvc.perform(get("/events/" + eventId)).andExpect(jsonPath("$.likeCount").value(0));

        String review = id(create(login(), event("BATTLE", "검수 대기", at(1, 19), at(1, 22))));
        expectProblem(authed(put("/events/" + review + "/like"), fan), 404, "EVENT_NOT_FOUND");
        expectProblem(mockMvc.perform(get("/events/" + review + "/comments")), 404, "EVENT_NOT_FOUND");
    }

    // ── 댓글 ──

    @Test
    void 댓글은_누구나_보고_회원이_쓰며_답글은_한_단계() throws Exception {
        TestTokens.Login admin = admin();
        TestTokens.Login fan = login();
        TestTokens.Login other = login();
        String eventId = publish(admin, event("BATTLE", "행사", at(1, 19), at(1, 22)));
        String otherEvent = publish(admin, event("JAM", "다른 행사", at(2, 19), at(2, 22)));

        expectStatus(mockMvc.perform(post("/events/" + eventId + "/comments").contentType(MediaType.APPLICATION_JSON)
                .content("{\"body\":\"질문\"}")), 401);
        String question = commentId(comment(fan, eventId, "  참가 자격이 있나요?  ", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.body").value("참가 자격이 있나요?"))
                .andExpect(jsonPath("$.author.host").value(false)));
        String answer = commentId(comment(admin, eventId, "누구나요", question).andExpect(status().isCreated())
                .andExpect(jsonPath("$.author.host").value(true)));
        expectProblem(comment(other, eventId, "답글의 답글", answer), 400, "REPLY_DEPTH");
        String elsewhere = commentId(comment(fan, otherEvent, "다른 곳", null));
        expectProblem(comment(other, eventId, "다른 행사 부모", elsewhere), 404, "COMMENT_NOT_FOUND");
        expectProblem(comment(other, eventId, " ", null), 400, "VALIDATION_FAILED");

        authed(put("/events/" + eventId + "/comments/" + answer + "/like"), other).andExpect(status().isNoContent());
        mockMvc.perform(get("/events/" + eventId + "/comments")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].replies[0].body").value("누구나요"))
                .andExpect(jsonPath("$.items[0].replies[0].likeCount").value(1))
                .andExpect(jsonPath("$.items[0].replies[0].likedByMe").value(false))
                .andExpect(jsonPath("$.items[0].replies[0].author.host").value(true));
        mockMvc.perform(get("/events/" + eventId)).andExpect(jsonPath("$.commentCount").value(2));

        // 남의 댓글은 못 지우고, 답글이 있는 댓글은 지워도 자리가 남는다
        expectProblem(authed(delete("/events/" + eventId + "/comments/" + question), other), 403, "FORBIDDEN");
        authed(delete("/events/" + eventId + "/comments/" + question), fan).andExpect(status().isNoContent());
        mockMvc.perform(get("/events/" + eventId + "/comments"))
                .andExpect(jsonPath("$.items[0].deleted").value(true))
                .andExpect(jsonPath("$.items[0].body").doesNotExist())
                .andExpect(jsonPath("$.items[0].author").doesNotExist())
                .andExpect(jsonPath("$.items[0].replies.length()").value(1));
        mockMvc.perform(get("/events/" + eventId)).andExpect(jsonPath("$.commentCount").value(1));
        expectProblem(authed(delete("/events/" + eventId + "/comments/" + question), fan), 404, "COMMENT_NOT_FOUND");

        // 취소된 행사: 댓글은 보이고 새로 못 쓰며, 내 댓글은 지울 수 있다
        authed(post("/events/" + eventId + "/cancel"), admin).andExpect(status().isNoContent());
        mockMvc.perform(get("/events/" + eventId + "/comments")).andExpect(status().isOk());
        expectProblem(comment(fan, eventId, "또 질문", null), 409, "EVENT_CANCELED");
        authed(delete("/events/" + eventId + "/comments/" + answer), admin).andExpect(status().isNoContent());
    }

    @Test
    void 주최_표시는_쓸_때_정해져_권한을_잃어도_남는다() throws Exception {
        TestTokens.Login owner = admin();
        Club c = club(owner);
        TestTokens.Login manager = c.joinWithRole("행사담당", "CLUB_MANAGE");
        String eventId = publish(owner, event("BATTLE", "동아리 행사", at(1, 19), at(1, 22)), c.id);
        comment(manager, eventId, "운영진 답", null).andExpect(jsonPath("$.author.host").value(true));

        jdbc.update("DELETE FROM club_role_permissions WHERE permission = 'CLUB_MANAGE'");
        comment(manager, eventId, "이제 일반 부원", null).andExpect(jsonPath("$.author.host").value(false));
        mockMvc.perform(get("/events/" + eventId + "/comments"))
                .andExpect(jsonPath("$.items[0].author.host").value(true))
                .andExpect(jsonPath("$.items[1].author.host").value(false));
    }

    // ── 알림 ──

    @Test
    void 댓글은_행사_관리자에게_답글은_부모_작성자에게_한_번만() throws Exception {
        TestTokens.Login owner = admin();
        Club c = club(owner);
        TestTokens.Login manager = c.joinWithRole("행사담당", "CLUB_MANAGE");
        TestTokens.Login member = c.join("부원");
        TestTokens.Login fan = login();
        TestTokens.Login fan2 = login();
        String eventId = publish(owner, event("BATTLE", "동아리 행사", at(1, 19), at(1, 22)), c.id);

        String question = commentId(comment(fan, eventId, "질문", null));
        assertThat(recipients("EVENT_COMMENTED")).containsExactlyInAnyOrder(userId(owner), userId(manager));
        authed(get("/me/notifications"), manager).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].body").value(Matchers.endsWith("님이 '동아리 행사'에 댓글을 달았어요")))
                .andExpect(jsonPath("$.items[0].target.kind").value("EVENT"))
                .andExpect(jsonPath("$.items[0].target.eventId").value(eventId))
                .andExpect(jsonPath("$.items[0].target.clubId").doesNotExist())
                .andExpect(jsonPath("$.items[0].club.name").value(c.name));
        assertThat(recipients("EVENT_COMMENTED")).doesNotContain(userId(member));

        // 주최자 쪽 답글: 질문한 사람에게 답글 알림만, 운영진끼리는 없음
        clearNotifications();
        comment(manager, eventId, "답", question);
        assertThat(recipients("EVENT_COMMENT_REPLIED")).containsExactly(userId(fan));
        assertThat(recipients("EVENT_COMMENTED")).isEmpty();

        // 다른 회원의 답글: 부모 작성자에게 답글, 운영진에게 댓글
        clearNotifications();
        comment(fan2, eventId, "저도요", question);
        assertThat(recipients("EVENT_COMMENT_REPLIED")).containsExactly(userId(fan));
        assertThat(recipients("EVENT_COMMENTED")).containsExactlyInAnyOrder(userId(owner), userId(manager));

        // 운영진의 댓글에 운영진이 아닌 회원이 답하면 그 운영진은 답글 알림 하나만
        clearNotifications();
        String notice = commentId(comment(manager, eventId, "공지", null));
        comment(fan, eventId, "넵", notice);
        assertThat(recipients("EVENT_COMMENT_REPLIED")).containsExactly(userId(manager));
        assertThat(recipients("EVENT_COMMENTED")).containsExactly(userId(owner));

        // 행사를 지우면 알림의 이동이 빈다
        authed(delete("/events/" + eventId), owner).andExpect(status().isNoContent());
        authed(get("/me/notifications"), owner)
                .andExpect(jsonPath("$.items[0].target").doesNotExist());
    }

    @Test
    void 개인_행사는_등록자에게_지운_동아리_행사는_받는_사람이_없다() throws Exception {
        TestTokens.Login host = admin();
        String personal = publish(host, event("JAM", "개인 잼", at(1, 19), at(1, 22)));
        comment(login(), personal, "질문", null);
        assertThat(recipients("EVENT_COMMENTED")).containsExactly(userId(host));
        comment(host, personal, "제 행사에 제가", null);
        assertThat(recipients("EVENT_COMMENTED")).containsExactly(userId(host));

        clearNotifications();
        TestTokens.Login owner = admin();
        Club c = club(owner);
        String clubEvent = publish(owner, event("JAM", "동아리 잼", at(1, 19), at(1, 22)), c.id);
        jdbc.update("UPDATE clubs SET deleted_at = now(), owner_user_id = NULL, owner_status = NULL WHERE public_id = ?::uuid", c.id);
        comment(login(), clubEvent, "질문", null).andExpect(status().isCreated());
        assertThat(recipients("EVENT_COMMENTED")).isEmpty();
    }

    // ── 도우미 ──

    private static Map<String, Object> external(String title, String startsAt, String endsAt) {
        Map<String, Object> body = with(event("BATTLE", title, startsAt, endsAt), "applyMethod", "EXTERNAL");
        body.put("externalUrl", "https://forms.example.com/a");
        return body;
    }

    private static String day(int days) {
        return TODAY.plusDays(days).toString();
    }

    private static String at(int days, int hour) {
        return SceneTime.startOf(TODAY.plusDays(days)).plusSeconds(hour * 3600L).toString();
    }

    private static Map<String, Object> event(String kind, String title, String startsAt, String endsAt,
            String... genres) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("kind", kind);
        body.put("title", title);
        body.put("startsAt", startsAt);
        body.put("endsAt", endsAt);
        body.put("region", "SEOUL");
        body.put("placeName", "연습실");
        body.put("address", "서울 마포구 어딘가 1");
        body.put("paid", false);
        body.put("applyMethod", "IN_APP");
        body.put("genres", List.of(genres));
        return body;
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

    private ResultActions comment(TestTokens.Login login, String eventId, String body, String parentId)
            throws Exception {
        String json = "{\"body\":" + json(body) + (parentId == null ? "" : ",\"parentId\":\"" + parentId + "\"") + "}";
        return authed(post("/events/" + eventId + "/comments").contentType(MediaType.APPLICATION_JSON).content(json),
                login);
    }

    private static String commentId(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.commentId");
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.eventId");
    }

    private List<Long> recipients(String type) {
        return jdbc.queryForList("SELECT user_id FROM notifications WHERE type = ?", Long.class, type);
    }

    private void clearNotifications() {
        jdbc.update("DELETE FROM notifications");
    }

    private static String json(Object value) {
        if (value instanceof Map<?, ?> map) {
            return map.entrySet().stream()
                    .map(e -> "\"" + e.getKey() + "\":" + json(e.getValue()))
                    .collect(Collectors.joining(",", "{", "}"));
        }
        if (value instanceof List<?> list) {
            return list.stream().map(EventBrowseApiTest::json).collect(Collectors.joining(",", "[", "]"));
        }
        if (value instanceof Boolean || value instanceof Number) {
            return value.toString();
        }
        return "\"" + value.toString().replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private Club club(TestTokens.Login owner) throws Exception {
        String name = "크루" + UUID.randomUUID().toString().substring(0, 6);
        String location = authed(post("/clubs").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"CREW\",\"name\":\"" + name + "\",\"region\":\"SEOUL\"}"), owner)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        return new Club(location.substring("/clubs/".length()), name);
    }

    final class Club {
        final String id;
        final String name;

        Club(String id, String name) {
            this.id = id;
            this.name = name;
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

    /** 서비스 관리자: 만든 행사가 검수 없이 공개된다 */
    private TestTokens.Login admin() {
        TestTokens.Login login = login();
        jdbc.update("INSERT INTO service_admins (user_id) SELECT id FROM users WHERE public_id = ?",
                login.userPublicId());
        return login;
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

    private static void expectStatus(ResultActions result, int status) throws Exception {
        result.andExpect(status().is(status));
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
    }
}
