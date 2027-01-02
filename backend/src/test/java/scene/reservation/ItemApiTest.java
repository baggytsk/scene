package scene.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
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
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.common.time.SceneTime;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 물품 등록 · 대여 · 반납 (FN-4). 진짜 토큰 · 필터 체인 · DB, 시계는 2026-12-01 09:00(서울) 고정 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class ItemApiTest {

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
    PendingReservationExpiryJob expiryJob;

    @Autowired
    ReservationReminderJob reminderJob;

    @Autowired
    ItemReturnReminderJob returnJob;

    @Autowired
    TransactionTemplate tx;

    // ── 물품 ──

    @Test
    void 물품을_만들고_고치며_이름은_공간과도_겹치지_않고_공간_목록에는_없다() throws Exception {
        Club c = club();
        String item = item(c, "스피커", "APPROVAL");
        space(c, "연습실");

        authed(get(c.path("/items")), c.member).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].name").value("스피커"))
                .andExpect(jsonPath("$.items[0].current").doesNotExist())
                .andExpect(jsonPath("$.availableCount").value(1))
                .andExpect(jsonPath("$.mine.length()").value(0));
        authed(get(c.path("/resources")), c.member)
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].name").value("연습실"));

        expectProblem(authed(json(post(c.path("/items")), itemJson("연습실", "AUTO")), c.owner), 409,
                "RESOURCE_NAME_TAKEN");
        expectProblem(authed(json(post(c.path("/items")), itemJson("마이크", "AUTO")), c.member), 403, "FORBIDDEN");
        authed(json(put(c.path("/items/" + item)), itemJson("큰 스피커", "AUTO")), c.owner)
                .andExpect(status().isNoContent());
        authed(get(c.path("/items/" + item)), c.member)
                .andExpect(jsonPath("$.item.name").value("큰 스피커"))
                .andExpect(jsonPath("$.item.approvalMode").value("AUTO"));
        expectProblem(authed(get(c.path("/items")), login()), 403, "FORBIDDEN");
        Club other = club();
        expectProblem(authed(get(other.path("/items/" + item)), other.owner), 404, "ITEM_NOT_FOUND");
    }

    @Test
    void 공간_API는_물품을_모르고_물품_API는_공간을_모른다() throws Exception {
        Club c = club();
        String item = item(c, "스피커", "AUTO");
        String space = space(c, "연습실");
        String loan = id(borrow(c, c.member, item, 1, 2));
        String at = "\"startsAt\":\"" + ReservationApiTest.at(5, 10) + "\",\"endsAt\":\"" + ReservationApiTest.at(5, 11) + "\"";

        expectProblem(authed(get(c.path("/resources/" + item + "/timetable")).param("from", TODAY.toString())
                .param("to", TODAY.toString()), c.owner), 404, "RESOURCE_NOT_FOUND");
        expectProblem(authed(json(post(c.path("/reservations")), "{\"resourceId\":\"" + item + "\"," + at + "}"),
                c.owner), 404, "RESOURCE_NOT_FOUND");
        expectProblem(authed(json(post(c.path("/resources/" + item + "/blocks")),
                "{" + at + ",\"cancelReservationIds\":[]}"), c.owner), 404, "RESOURCE_NOT_FOUND");
        expectProblem(authed(delete(c.path("/resources/" + item)), c.owner), 404, "RESOURCE_NOT_FOUND");
        expectProblem(authed(get(c.path("/reservations/" + loan)), c.member), 404, "RESERVATION_NOT_FOUND");
        expectProblem(authed(json(put(c.path("/reservations/" + loan + "/owner")),
                "{\"userId\":\"" + c.owner.userPublicId() + "\"}"), c.owner), 404, "RESERVATION_NOT_FOUND");

        expectProblem(authed(get(c.path("/items/" + space)), c.owner), 404, "ITEM_NOT_FOUND");
        expectProblem(borrow(c, c.owner, space, 1, 1), 404, "ITEM_NOT_FOUND");
        // 홈의 내 일정에도 물품은 없다
        authed(get("/me/reservations"), c.member).andExpect(jsonPath("$.items.length()").value(0));
    }

    // ── 신청 ──

    @Test
    void 오늘_빌려_승인받고_반납하면_같은_날_다른_사람이_바로_빌린다() throws Exception {
        Club c = club();
        TestTokens.Login other = c.join("멤버");
        String item = item(c, "스피커", "APPROVAL");
        item(c, "마이크", "AUTO");

        ResultActions requested = borrow(c, c.member, item, 0, 2);
        requested.andExpect(status().isCreated())
                .andExpect(jsonPath("$.state").value("PENDING"))
                .andExpect(jsonPath("$.startsOn").value(TODAY.toString()))
                .andExpect(jsonPath("$.returnsOn").value(TODAY.plusDays(2).toString()))
                .andExpect(jsonPath("$.mine").value(true));
        String loan = id(requested);
        expectProblem(borrow(c, c.member, item, 1, 1), 409, "RESERVATION_DUPLICATE_PENDING");
        authed(get(c.path("/item-reservations")), c.owner).andExpect(jsonPath("$.items[0].state").value("PENDING"));
        expectProblem(authed(get(c.path("/item-reservations")), c.member), 403, "FORBIDDEN");
        // 공간 승인 대기 목록에는 섞이지 않는다
        authed(get(c.path("/reservations")).param("status", "PENDING"), c.owner)
                .andExpect(jsonPath("$.items.length()").value(0));

        authed(post(c.path("/reservations/" + loan + "/approve")), c.owner).andExpect(status().is2xxSuccessful());
        // 만든 순서라 스피커가 먼저
        authed(get(c.path("/items")), other)
                .andExpect(jsonPath("$.items[0].current.returnsOn").value(TODAY.plusDays(2).toString()))
                .andExpect(jsonPath("$.items[0].current.overdue").value(false))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.availableCount").value(1));
        expectProblem(borrow(c, other, item, 2, 3), 409, "RESERVATION_CONFLICT");
        expectProblem(giveBack(c, other, loan), 403, "FORBIDDEN");

        giveBack(c, c.member, loan).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("RETURNED"));
        // 운영진이 또 눌러도 처음 누른 사람이 남는다
        giveBack(c, c.owner, loan).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT returned_by_user_id FROM reservations WHERE public_id = ?::uuid",
                Long.class, loan)).isEqualTo(userId(c.member));
        authed(get(c.path("/items")), other).andExpect(jsonPath("$.availableCount").value(2));
        borrow(c, other, item, 0, 0).andExpect(status().isCreated());
    }

    @Test
    void 바로_이어지는_날짜는_되고_하루라도_겹치면_안_된다() throws Exception {
        Club c = club();
        String item = item(c, "스피커", "AUTO");
        borrow(c, c.member, item, 3, 5).andExpect(status().isCreated()).andExpect(jsonPath("$.state").value("RESERVED"));
        borrow(c, c.owner, item, 6, 6).andExpect(status().isCreated());
        borrow(c, c.owner, item, 1, 2).andExpect(status().isCreated());
        expectProblem(borrow(c, c.owner, item, 5, 5), 409, "RESERVATION_CONFLICT");
        authed(get(c.path("/items/" + item)), c.member)
                .andExpect(jsonPath("$.reservations.length()").value(3))
                .andExpect(jsonPath("$.reservations[1].returnsOn").value(TODAY.plusDays(5).toString()));
    }

    @Test
    void 기간은_14일까지_시작은_30일_뒤까지() throws Exception {
        Club c = club();
        String item = item(c, "스피커", "AUTO");
        expectProblem(borrow(c, c.member, item, -1, 1), 400, "RESERVATION_IN_PAST");
        expectProblem(borrow(c, c.member, item, 0, 14), 400, "RESERVATION_TOO_LONG");
        borrow(c, c.member, item, 0, 13).andExpect(status().isCreated());
        expectProblem(borrow(c, c.member, item, 31, 31), 400, "OUTSIDE_BOOKING_WINDOW");
        borrow(c, c.member, item, 30, 43).andExpect(status().isCreated());
        borrow(c, c.member, item, 20, 19).andExpect(status().is4xxClientError());
    }

    @Test
    void 자정_전에는_오늘_대기를_승인하고_자정이_지나면_자동_거절된다() throws Exception {
        Club c = club();
        String item = item(c, "스피커", "APPROVAL");
        String other = item(c, "마이크", "APPROVAL");
        String first = id(borrow(c, c.member, item, 0, 1));
        String second = id(borrow(c, c.member, other, 0, 1));

        clock.advance(Duration.ofHours(15).minusSeconds(1));
        assertThat(expiryJob.expireAll()).isZero();
        TestTokens.Login owner = again(c.owner);
        authed(post(c.path("/reservations/" + first + "/approve")), owner).andExpect(status().is2xxSuccessful());

        clock.advance(Duration.ofSeconds(1));
        expectProblem(authed(post(c.path("/reservations/" + second + "/approve")), owner), 409,
                "RESERVATION_STATE_CHANGED");
        authed(get(c.path("/item-reservations/" + second)), owner)
                .andExpect(jsonPath("$.state").value("REJECTED")).andExpect(jsonPath("$.endReason").value("EXPIRED"));
        assertThat(expiryJob.expireAll()).isEqualTo(1);
        assertThat(stateOf(second)).isEqualTo("REJECTED:EXPIRED");
    }

    @Test
    void 확정은_시작_전까지만_취소하고_시작일부터는_반납만() throws Exception {
        Club c = club();
        String item = item(c, "스피커", "AUTO");
        String today = id(borrow(c, c.member, item, 0, 0));
        String later = id(borrow(c, c.member, item, 1, 1));

        expectProblem(authed(post(c.path("/reservations/" + today + "/cancel")), c.member), 409,
                "RESERVATION_STATE_CHANGED");
        expectProblem(giveBack(c, c.member, later), 409, "RESERVATION_STATE_CHANGED");
        authed(post(c.path("/reservations/" + later + "/cancel")), c.member).andExpect(status().is2xxSuccessful());
        expectProblem(giveBack(c, c.member, later), 409, "RESERVATION_STATE_CHANGED");
        giveBack(c, c.owner, today).andExpect(status().isOk());

        // 오늘 시작하는 대기는 취소할 수 있다
        String approval = item(c, "마이크", "APPROVAL");
        String pending = id(borrow(c, c.member, approval, 0, 0));
        authed(post(c.path("/reservations/" + pending + "/cancel")), c.member).andExpect(status().is2xxSuccessful());
    }

    @Test
    void 사용_목적은_본인과_승인_권한자만_본다() throws Exception {
        Club c = club();
        TestTokens.Login other = c.join("멤버");
        String item = item(c, "스피커", "AUTO");
        String loan = id(authed(json(post(c.path("/items/" + item + "/reservations")), "{\"startsOn\":\"" + TODAY
                + "\",\"returnsOn\":\"" + TODAY + "\",\"memo\":\"버스킹\"}"), c.member));
        String path = c.path("/item-reservations/" + loan);
        authed(get(path), c.member).andExpect(jsonPath("$.memo").value("버스킹"));
        authed(get(path), c.owner).andExpect(jsonPath("$.memo").value("버스킹"));
        authed(get(path), other).andExpect(status().isOk()).andExpect(jsonPath("$.memo").doesNotExist());
        authed(get(c.path("/items/" + item)), other).andExpect(jsonPath("$.reservations[0].memo").doesNotExist());
        expectProblem(authed(get(path), login()), 403, "FORBIDDEN");
    }

    // ── 정리 ──

    @Test
    void 나가면_시작_전만_취소하고_빌려_간_것은_남겨_운영진에게_알린다() throws Exception {
        Club c = club();
        String item = item(c, "스피커", "AUTO");
        String approval = item(c, "마이크", "APPROVAL");
        String out = id(borrow(c, c.member, item, 0, 1));
        String later = id(borrow(c, c.member, item, 5, 5));
        String pending = id(borrow(c, c.member, approval, 0, 0));

        authed(delete(c.path("/members/me")), c.member).andExpect(status().is2xxSuccessful());
        assertThat(stateOf(out)).isEqualTo("CONFIRMED:");
        assertThat(stateOf(later)).isEqualTo("CANCELED:MEMBER_LEFT");
        assertThat(stateOf(pending)).isEqualTo("CANCELED:MEMBER_LEFT");
        assertThat(overdueRecipients()).containsExactly(userId(c.owner));

        // 기한이 지나도 같은 사람에게 또 가지 않는다
        clock.advance(Duration.ofDays(2));
        remindReturns();
        assertThat(overdueRecipients()).containsExactly(userId(c.owner));
        giveBack(c, again(c.owner), out).andExpect(status().isOk());
    }

    @Test
    void 빌려_간_물품은_지울_수_없고_반납하면_지우며_시작_전_예약은_취소된다() throws Exception {
        Club c = club();
        String item = item(c, "스피커", "AUTO");
        String out = id(borrow(c, c.member, item, 0, 1));
        String later = id(borrow(c, c.member, item, 5, 5));

        expectProblem(authed(delete(c.path("/items/" + item)), c.owner), 409, "ITEM_NOT_RETURNED");
        assertThat(stateOf(later)).isEqualTo("CONFIRMED:");
        giveBack(c, c.owner, out).andExpect(status().isOk());
        authed(delete(c.path("/items/" + item)), c.owner).andExpect(status().isNoContent());
        assertThat(stateOf(later)).isEqualTo("CANCELED:RESOURCE_DELETED");
        assertThat(stateOf(out)).isEqualTo("RETURNED:");
        authed(get(c.path("/items")), c.member).andExpect(jsonPath("$.items.length()").value(0));
        authed(get(c.path("/item-reservations/" + out)), c.member).andExpect(jsonPath("$.itemName").value("스피커"));
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RESERVATION_CANCELED'")).isEqualTo(1);
    }

    @Test
    void 동아리를_지우면_오늘_시작하는_물품_대기도_취소된다() throws Exception {
        Club c = club();
        String approval = item(c, "마이크", "APPROVAL");
        // 소유자 혼자일 때만 지울 수 있고 소유자 신청은 바로 확정되므로, 대기로 되돌려 둔다
        String pending = id(borrow(c, c.owner, approval, 0, 0));
        jdbc.update("UPDATE reservations SET status = 'PENDING', decided_at = NULL, decided_by_user_id = NULL");
        authed(delete(c.path("/members/me")), c.member).andExpect(status().is2xxSuccessful());
        authed(delete("/clubs/" + c.id), c.owner).andExpect(status().is2xxSuccessful());
        assertThat(stateOf(pending)).isEqualTo("CANCELED:CLUB_DELETED");
    }

    // ── 알림 ──

    @Test
    void 반납일_아침에_빌린_사람에게_다음_날_늦으면_운영진에게도_한_번씩() throws Exception {
        Club c = club();
        String item = item(c, "스피커", "AUTO");
        String loan = id(borrow(c, c.member, item, 0, 1));

        remindReturns();
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RESERVATION_ENDING'")).isZero();
        clock.advance(Duration.ofDays(1));
        remindReturns();
        remindReturns();
        assertThat(jdbc.queryForList("SELECT user_id FROM notifications WHERE type = 'RESERVATION_ENDING'",
                Long.class)).containsExactly(userId(c.member));

        clock.advance(Duration.ofDays(1));
        remindReturns();
        remindReturns();
        assertThat(overdueRecipients()).containsExactlyInAnyOrder(userId(c.member), userId(c.owner));
        TestTokens.Login member = again(c.member);
        authed(get(c.path("/items")), member).andExpect(jsonPath("$.items[0].current.overdue").value(true))
                .andExpect(jsonPath("$.mine[0].state").value("OVERDUE"));
        authed(get("/me/notifications"), member)
                .andExpect(jsonPath("$.items[0].body").value("아직 반납되지 않았어요: 스피커 (반납일 12/2)"))
                .andExpect(jsonPath("$.items[0].target.kind").value("ITEM_RESERVATION"))
                .andExpect(jsonPath("$.items[0].target.reservationId").value(loan));
    }

    @Test
    void 물품에는_10분_전_알림이_없다() throws Exception {
        Club c = club();
        String item = item(c, "스피커", "AUTO");
        borrow(c, c.member, item, 1, 1).andExpect(status().isCreated());
        clock.advance(Duration.ofHours(15).minusMinutes(5));
        assertThat(tx.<Integer>execute(s -> reminderJob.remind())).isZero();
        clock.advance(Duration.ofDays(1));
        assertThat(tx.<Integer>execute(s -> reminderJob.remind())).isZero();
    }

    // ── 끝난 내 대여 ──

    @Test
    void 끝난_내_대여는_반납_거절_취소가_늦게_끝난_순으로_90일() throws Exception {
        Club c = club();
        String item = item(c, "스피커", "APPROVAL");
        ended(c, c.member);
        String returned = id(borrow(c, c.member, item, 0, 0));
        authed(post(c.path("/reservations/" + returned + "/approve")), c.owner).andExpect(status().isOk());
        String rejected = id(borrow(c, c.member, item, 3, 3));
        String hidden = id(borrow(c, c.member, item, 4, 4));
        String canceled = id(borrow(c, c.member, item, 5, 5));
        String open = id(borrow(c, c.member, item, 6, 6));
        ended(c, c.member);

        clock.advance(Duration.ofMinutes(1));
        authed(json(post(c.path("/reservations/" + rejected + "/reject")),
                "{\"reason\":\"동아리 행사\",\"shareReason\":true}"), c.owner).andExpect(status().isOk());
        clock.advance(Duration.ofMinutes(1));
        authed(json(post(c.path("/reservations/" + hidden + "/reject")), "{\"reason\":\"메모\"}"), c.owner)
                .andExpect(status().isOk());
        clock.advance(Duration.ofMinutes(1));
        giveBack(c, c.member, returned).andExpect(status().isOk());
        clock.advance(Duration.ofMinutes(1));
        authed(post(c.path("/reservations/" + canceled + "/cancel")), c.member).andExpect(status().isOk());
        // 지운 물품의 기록도 남는다
        String gone = item(c, "마이크", "APPROVAL");
        String lost = id(borrow(c, c.member, gone, 2, 2));
        clock.advance(Duration.ofMinutes(1));
        authed(delete(c.path("/items/" + gone)), c.owner).andExpect(status().isNoContent());

        ended(c, c.member, lost, canceled, returned, hidden, rejected)
                .andExpect(jsonPath("$.items[0].itemName").value("마이크"))
                .andExpect(jsonPath("$.items[2].state").value("RETURNED"))
                .andExpect(jsonPath("$.items[2].returnedAt").isNotEmpty())
                .andExpect(jsonPath("$.items[3].rejectReason").doesNotExist())
                .andExpect(jsonPath("$.items[4].rejectReason").value("동아리 행사"));
        // 남의 것은 승인 권한자의 목록에도 없고, 부원이 아니면 막는다
        ended(c, c.owner);
        expectProblem(authed(get(c.path("/item-reservations/mine")), login()), 403, "FORBIDDEN");

        // 일괄 처리 전이라도 시작일이 끝난 대기는 거절로 보인다
        clock.advance(Duration.ofDays(7));
        c.member = again(c.member);
        ended(c, c.member, open, lost, canceled, returned, hidden, rejected)
                .andExpect(jsonPath("$.items[0].state").value("REJECTED"))
                .andExpect(jsonPath("$.items[0].endReason").value("EXPIRED"));
        clock.advance(Duration.ofDays(83));
        c.member = again(c.member);
        ended(c, c.member, open);
    }

    private ResultActions ended(Club c, TestTokens.Login who, String... ids) throws Exception {
        return authed(get(c.path("/item-reservations/mine")), who).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].reservationId").value(org.hamcrest.Matchers.equalTo(List.of(ids))));
    }

    // ── 도우미 ──

    private void remindReturns() {
        tx.execute(s -> returnJob.remind());
    }

    private List<Long> overdueRecipients() {
        return jdbc.queryForList("SELECT user_id FROM notifications WHERE type = 'ITEM_OVERDUE'", Long.class);
    }

    private TestTokens.Login again(TestTokens.Login login) {
        return testTokens.again(login, ClientType.APP);
    }

    private String item(Club c, String name, String mode) throws Exception {
        String location = authed(json(post(c.path("/items")), itemJson(name, mode)), c.owner)
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        return location.substring(location.lastIndexOf('/') + 1);
    }

    private static String itemJson(String name, String mode) {
        return "{\"name\":\"" + name + "\",\"approvalMode\":\"" + mode + "\"}";
    }

    private String space(Club c, String name) throws Exception {
        return JsonPath.read(authed(json(post(c.path("/resources")), "{\"name\":\"" + name
                + "\",\"approvalMode\":\"AUTO\",\"bookingWindowDays\":14,\"returnRecordEnabled\":false}"), c.owner)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.resourceId");
    }

    private ResultActions borrow(Club c, TestTokens.Login login, String item, int from, int to) throws Exception {
        return authed(json(post(c.path("/items/" + item + "/reservations")), "{\"startsOn\":\""
                + TODAY.plusDays(from) + "\",\"returnsOn\":\"" + TODAY.plusDays(to) + "\"}"), login);
    }

    private ResultActions giveBack(Club c, TestTokens.Login login, String loan) throws Exception {
        return authed(post(c.path("/item-reservations/" + loan + "/return")), login);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    /** 동아리 하나: 소유자 + 멤버 */
    private Club club() throws Exception {
        TestTokens.Login owner = login();
        String location = authed(post("/clubs").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"CREW\",\"name\":\"크루" + UUID.randomUUID().toString().substring(0, 6)
                        + "\",\"region\":\"SEOUL\"}"), owner)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        Club club = new Club(location.substring("/clubs/".length()), owner);
        club.member = club.join("멤버");
        return club;
    }

    final class Club {
        final String id;
        final TestTokens.Login owner;
        TestTokens.Login member;

        Club(String id, TestTokens.Login owner) {
            this.id = id;
            this.owner = owner;
        }

        String path(String rest) {
            return "/clubs/" + id + rest;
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
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.reservationId");
    }

    private String stateOf(String reservationId) {
        return jdbc.queryForObject("SELECT status || ':' || coalesce(end_reason, '') FROM reservations "
                + "WHERE public_id = ?::uuid", String.class, reservationId);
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
