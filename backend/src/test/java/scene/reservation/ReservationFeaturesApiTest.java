package scene.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import org.awaitility.Awaitility;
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
import scene.common.time.SceneTime;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;
import scene.user.WithdrawalRequested;

/** 거절 사유 · 내 예약의 탭 · 빈 시간 · 정기 예약의 부원 · 점검 · 예약 가능 시간. 시계는 2026-12-01(화) 09:00(서울) */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class ReservationFeaturesApiTest {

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
    ReturnCleanupJob cleanup;
    @Autowired
    ApplicationEventPublisher events;
    @Autowired
    TransactionTemplate tx;

    private String club;
    private TestTokens.Login owner;
    private TestTokens.Login member;
    private TestTokens.Login other;

    @BeforeEach
    void club() throws Exception {
        owner = login();
        String location = send(post("/clubs"), owner, "{\"type\":\"CREW\",\"name\":\"크루"
                + UUID.randomUUID().toString().substring(0, 6) + "\",\"region\":\"SEOUL\"}")
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        club = location.substring("/clubs/".length());
        member = join();
        other = join();
    }

    // ── 거절 사유 ──

    @Test
    void 거절_사유는_전달했을_때만_신청자에게_보이고_다른_부원에게는_안_보인다() throws Exception {
        String room = room("연습실", "APPROVAL", "");
        String shared = id(reserve(member, room, at(1, 19), at(1, 21), "\"participantIds\":[" + q(other) + "]"));
        reject(shared, "{\"reason\":\" 동아리 행사 \",\"shareReason\":true}").andExpect(status().isOk())
                .andExpect(jsonPath("$.rejectReason").value("동아리 행사"));
        assertReason(member, shared, "동아리 행사");
        assertReason(owner, shared, "동아리 행사");
        assertReason(other, shared, null);
        assertReason(join(), shared, null);
        ended(member).andExpect(jsonPath("$.items[0].reservation.rejectReason").value("동아리 행사"))
                .andExpect(jsonPath("$.items[0].resourceName").value("연습실"));
        // 함께 쓰는 사람의 목록에도 예약은 있고 사유는 없다
        ended(other).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].reservation.rejectReason").doesNotExist());
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RESERVATION_REJECTED'")).isEqualTo(2);

        // 전달 표시가 없으면 승인 권한자만
        String hidden = id(reserve(member, room, at(2, 19), at(2, 21), null));
        reject(hidden, "{\"reason\":\"운영진 메모\"}").andExpect(status().isOk());
        assertReason(member, hidden, null);
        assertReason(owner, hidden, "운영진 메모");

        // 본문 없이(빌드 7)도 거절되고, 금칙어와 201자는 막는다
        String plain = id(reserve(member, room, at(3, 19), at(3, 21), null));
        expectProblem(reject(plain, "{\"reason\":\"시바새끼\",\"shareReason\":true}"), 400, "VALIDATION_FAILED");
        expectProblem(reject(plain, "{\"reason\":\"" + "가".repeat(201) + "\"}"), 400, "VALIDATION_FAILED");
        authed(post(path("/reservations/" + plain + "/reject")), owner).andExpect(status().isOk())
                .andExpect(jsonPath("$.rejectReason").doesNotExist());

        // 지우기: 승인 권한자만
        expectProblem(authed(delete(path("/reservations/" + shared + "/reject-reason")), member), 403, "FORBIDDEN");
        authed(delete(path("/reservations/" + shared + "/reject-reason")), owner).andExpect(status().isNoContent());
        assertReason(member, shared, null);
        assertReason(owner, shared, null);
    }

    @Test
    void 물품의_거절_사유도_같다() throws Exception {
        String item = item("앰프", "");
        String loan = id(send(post(path("/items/" + item + "/reservations")), member,
                "{\"startsOn\":\"" + TODAY.plusDays(1) + "\",\"returnsOn\":\"" + TODAY.plusDays(2) + "\"}"));
        reject(loan, "{\"reason\":\"공연에 써요\",\"shareReason\":true}").andExpect(status().isOk());
        authed(get(path("/item-reservations/" + loan)), member)
                .andExpect(jsonPath("$.rejectReason").value("공연에 써요"));
        authed(get(path("/item-reservations/" + loan)), other)
                .andExpect(status().isOk()).andExpect(jsonPath("$.rejectReason").doesNotExist());
        jdbc.update("UPDATE reservations SET reject_reason_shared = false");
        authed(get(path("/item-reservations/" + loan)), member).andExpect(jsonPath("$.rejectReason").doesNotExist());
        authed(get(path("/item-reservations/" + loan)), owner)
                .andExpect(jsonPath("$.rejectReason").value("공연에 써요"));
    }

    @Test
    void 거절_사유는_90일이_지나면_목록과_함께_사라지고_새벽_작업이_비운다() throws Exception {
        String room = room("연습실", "APPROVAL", "");
        String rejected = id(reserve(member, room, at(1, 19), at(1, 21), null));
        reject(rejected, "{\"reason\":\"시간 조정 필요\",\"shareReason\":true}");

        clock.advance(Duration.ofDays(90).minusMinutes(1));
        assertReason(member, rejected, "시간 조정 필요");
        ended(member).andExpect(jsonPath("$.items.length()").value(1));
        assertThat(cleanup.cleanAll()).isZero();

        clock.advance(Duration.ofMinutes(1));
        assertReason(member, rejected, null);
        assertReason(owner, rejected, null);
        ended(member).andExpect(jsonPath("$.items.length()").value(0));
        assertThat(cleanup.cleanAll()).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM reservations WHERE reject_reason IS NOT NULL OR reject_reason_shared"))
                .isZero();
    }

    // ── 내 예약 · 승인 ──

    @Test
    void 내_예약은_다가오는_지난_거절과_취소로_나뉜다() throws Exception {
        String room = room("연습실", "AUTO", "");
        String past = id(reserve(member, room, at(0, 10), at(0, 11), "\"participantIds\":[" + q(other) + "]"));
        String canceled = id(reserve(member, room, at(1, 10), at(1, 11), null));
        authed(post(path("/reservations/" + canceled + "/cancel")), owner).andExpect(status().isOk());
        String next = id(reserve(member, room, at(2, 10), at(2, 11), null));
        mine(member, "PAST").andExpect(jsonPath("$.items.length()").value(0));

        clock.advance(Duration.ofHours(2));
        for (TestTokens.Login who : List.of(member, other)) {
            mine(who, "PAST").andExpect(jsonPath("$.items[*].reservation.reservationId", contains(past)));
        }
        mine(member, "UPCOMING").andExpect(jsonPath("$.items[*].reservation.reservationId", contains(next)));
        ended(member).andExpect(jsonPath("$.items[*].reservation.reservationId", contains(canceled)))
                .andExpect(jsonPath("$.items[0].reservation.endReason").value("CANCELED_BY_APPROVER"))
                .andExpect(jsonPath("$.items[0].decidedAt").isNotEmpty())
                .andExpect(jsonPath("$.items[0].resourceDeleted").value(false));
        ended(other).andExpect(jsonPath("$.items.length()").value(0));
        expectProblem(mine(login(), "PAST"), 403, "FORBIDDEN");
        expectProblem(mine(member, "NOPE"), 400, "MALFORMED_REQUEST");

        clock.advance(Duration.ofDays(90));
        mine(member, "PAST").andExpect(jsonPath("$.items[*].reservation.reservationId", contains(next)));
    }

    @Test
    void 최근_처리에는_사람이_승인하고_거절한_것만_7일_나온다() throws Exception {
        String room = room("연습실", "APPROVAL", "");
        String auto = room("자유", "AUTO", "");
        String approved = id(reserve(member, room, at(1, 10), at(1, 12), null));
        String overlapped = id(reserve(other, room, at(1, 11), at(1, 13), null));
        String rejected = id(reserve(member, room, at(2, 10), at(2, 11), null));
        reserve(member, auto, at(1, 10), at(1, 11), null);
        reserve(owner, room, at(3, 10), at(3, 11), "\"ownerId\":" + q(member));
        recur(owner, room, 5, 19, 21, TODAY.plusDays(14), "[]").andExpect(status().isCreated());
        // 승인 권한자가 대기를 열면 같은 시간의 다른 신청이 보인다. 신청자에게는 안 보인다
        detail(owner, approved).andExpect(jsonPath("$.overlaps[*].reservationId", contains(overlapped)));
        detail(member, approved).andExpect(jsonPath("$.overlaps", empty()));
        detail(owner, rejected).andExpect(jsonPath("$.overlaps", empty()));

        clock.advance(Duration.ofMinutes(5));
        authed(post(path("/reservations/" + approved + "/approve")), owner).andExpect(status().isOk());
        clock.advance(Duration.ofMinutes(5));
        reject(rejected, "{\"reason\":\"점검, 공사\",\"shareReason\":true}");
        detail(owner, approved).andExpect(jsonPath("$.overlaps", empty()));

        authed(get(path("/reservations/recent-decisions")), owner).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].reservation.reservationId", contains(rejected, approved)))
                .andExpect(jsonPath("$.items[0].reservation.rejectReason").value("점검, 공사"));
        expectProblem(authed(get(path("/reservations/recent-decisions")), member), 403, "FORBIDDEN");
        clock.advance(Duration.ofDays(7));
        authed(get(path("/reservations/recent-decisions")), owner)
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void 오늘_전체에는_확정_예약만_시간_공간_예약자_제목으로_나온다() throws Exception {
        String room = room("연습실", "APPROVAL", "");
        reserve(owner, room, at(0, 23), at(1, 1), "\"memo\":\"자정 넘김\",\"participantIds\":[" + q(other) + "]");
        reserve(owner, room, at(0, 10), at(0, 11), "\"memo\":\"아침\"");
        reserve(member, room, at(0, 15), at(0, 16), "\"memo\":\"대기\"");
        reserve(owner, room, at(1, 10), at(1, 11), "\"memo\":\"내일\"");
        block(room, at(0, 20), at(0, 21));

        String body = authed(get(path("/reservations/today")), member).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].title", contains("아침", "자정 넘김")))
                .andExpect(jsonPath("$.items[0].resourceName").value("연습실"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("participants", other.userPublicId().toString());
        expectProblem(authed(get(path("/reservations/today")), login()), 403, "FORBIDDEN");
        clock.advance(Duration.ofHours(15));
        authed(get(path("/reservations/today")), member)
                .andExpect(jsonPath("$.items[*].title", contains("자정 넘김", "내일")));
    }

    @Test
    void 홈_바로가기는_내가_직접_예약한_마지막_공간이다() throws Exception {
        String room = room("A", "AUTO", "");
        String second = room("B", "AUTO", "");
        authed(get("/me/reservations"), member).andExpect(jsonPath("$.lastReserved").doesNotExist());
        reserve(member, room, at(1, 10), at(1, 11), null);
        clock.advance(Duration.ofMinutes(1));
        String last = id(reserve(member, second, at(1, 10), at(1, 11), null));
        clock.advance(Duration.ofMinutes(1));
        // 대리 예약과 정기 회차는 세지 않는다
        reserve(owner, room, at(2, 10), at(2, 11), "\"ownerId\":" + q(member));
        recur(owner, room, 5, 19, 21, TODAY.plusDays(14), "[]");
        authed(post(path("/reservations/" + last + "/cancel")), member).andExpect(status().isOk());
        authed(get("/me/reservations"), member).andExpect(jsonPath("$.lastReserved.resourceId").value(second))
                .andExpect(jsonPath("$.lastReserved.clubId").value(club))
                .andExpect(jsonPath("$.lastReserved.resourceName").value("B"));
        authed(get("/me/reservations"), owner).andExpect(jsonPath("$.lastReserved.resourceId").doesNotExist());
        authed(delete(path("/resources/" + second)), owner).andExpect(status().isNoContent());
        authed(get("/me/reservations"), member).andExpect(jsonPath("$.lastReserved.resourceId").value(room));
    }

    // ── 빈 시간 · 함께 쓰는 사람 ──

    @Test
    void 빈_시간은_같은_날_뒤쪽이_먼저고_없으면_같은_시각의_다음_날이다() throws Exception {
        String room = room("가", "APPROVAL", "");
        reserve(owner, room, at(1, 18), at(1, 20), null);
        reserve(other, room, at(1, 21), at(1, 22), null); // 승인 대기도 빈 시간이 아니다
        slots(member, room, at(1, 18), 1).andExpect(jsonPath("$.items[0].startsAt").value(at(1, 20).toString()))
                .andExpect(jsonPath("$.items.length()").value(1));
        // 두 시간은 22시부터 자정까지. 끝이 다음 날로 넘어가도 된다
        slots(member, room, at(1, 18), 2).andExpect(jsonPath("$.items[0].startsAt").value(at(1, 22).toString()));
        slots(member, room, at(1, 18), 3).andExpect(jsonPath("$.items[0].startsAt").value(at(1, 22).toString()));
        // 그날 뒤쪽이 모두 차면 같은 시각이 빈 첫 날
        block(room, at(1, 22), at(2, 19));
        slots(member, room, at(1, 18), 2).andExpect(jsonPath("$.items[0].startsAt").value(at(3, 18).toString()));
        // 7일 안에 없으면 비어 있다
        authed(put(path("/resources/" + room + "/maintenance")).contentType(MediaType.APPLICATION_JSON)
                .content("{}"), member).andExpect(status().isBadRequest());
        block(room, at(2, 20), at(20, 0));
        slots(member, room, at(1, 18), 2).andExpect(jsonPath("$.items", empty()));

        expectProblem(slots(member, room, at(1, 18).plusSeconds(60), 1), 400, "VALIDATION_FAILED");
        expectProblem(slots(member, room, at(-1, 18), 1), 400, "VALIDATION_FAILED");
        expectProblem(slots(member, room, at(1, 18), 25), 400, "VALIDATION_FAILED");
        expectProblem(slots(login(), room, at(1, 18), 1), 403, "FORBIDDEN");
    }

    @Test
    void 다른_공간은_규칙에_맞는_것만_이름순_셋까지_권한다() throws Exception {
        String asked = room("찬 방", "AUTO", "");
        block(asked, at(1, 0), at(12, 0));
        room("가능 1", "AUTO", "");
        room("가능 2", "AUTO", "");
        room("가능 3", "AUTO", "");
        room("가능 4", "AUTO", "");
        room("ㄱ 한 시간만", "AUTO", ",\"maxHours\":1");
        room("ㄱ 낮에만", "AUTO", ",\"openHours\":{\"openHour\":9,\"closeHour\":18}");
        String busy = room("ㄱ 바쁨", "AUTO", "");
        reserve(owner, busy, at(1, 19), at(1, 20), null);

        slots(member, asked, at(1, 18), 2)
                .andExpect(jsonPath("$.items[*].resourceName", contains("가능 1", "가능 2", "가능 3")));
        // 승인 권한자에게는 최대 시간과 예약 가능 시간을 빼 준다
        slots(owner, asked, at(1, 18), 2).andExpect(jsonPath("$.items.length()").value(3));
        // 예약 기간(14일) 밖은 권하지 않는다
        slots(member, asked, at(15, 18), 2).andExpect(jsonPath("$.items", empty()));
    }

    @Test
    void 최근_함께한_부원은_내가_있던_예약의_사람만_최근_순이다() throws Exception {
        String room = room("연습실", "AUTO", "");
        TestTokens.Login third = join();
        TestTokens.Login gone = join();
        reserve(member, room, at(0, 10), at(0, 11), "\"participantIds\":[" + q(other) + "," + q(gone) + "]");
        reserve(third, room, at(0, 12), at(0, 13), "\"participantIds\":[" + q(member) + "," + q(owner) + "]");
        reserve(owner, room, at(0, 14), at(0, 15), "\"participantIds\":[" + q(third) + "]");
        reserve(member, room, at(5, 10), at(5, 11), "\"participantIds\":[" + q(owner) + "]");
        partners(member).andExpect(jsonPath("$.userIds", empty()));
        clock.advance(Duration.ofHours(7));
        authed(delete(path("/members/me")), gone).andExpect(status().isNoContent());
        partners(member).andExpect(jsonPath("$.userIds[2]").value(other.userPublicId().toString()))
                .andExpect(jsonPath("$.userIds", containsInAnyOrder(uuids(owner, third, other))));
        clock.advance(Duration.ofDays(90));
        partners(member).andExpect(jsonPath("$.userIds", contains(owner.userPublicId().toString())));
    }

    // ── 정기 예약의 부원 ──

    @Test
    void 정기_예약의_부원은_회차마다_들어가고_고친_사람만_바뀐다() throws Exception {
        String room = room("연습실", "AUTO", "");
        TestTokens.Login third = join();
        String rule = JsonPath.read(recur(owner, room, 5, 19, 21, TODAY.plusDays(17), "[" + q(member) + "," + q(other)
                + "," + q(owner) + "]").andExpect(status().isCreated())
                .andExpect(jsonPath("$.participants.length()").value(2))
                .andReturn().getResponse().getContentAsString(), "$.recurrenceId");
        assertThat(attended(member)).isEqualTo(3);
        assertThat(attended(owner)).as("담당자는 함께 쓰는 사람에 넣지 않는다").isZero();
        mine(member, "UPCOMING").andExpect(jsonPath("$.items.length()").value(3));

        // 한 회차에서 스스로 빠진 사람은 다른 사람을 더해도 되돌아오지 않는다
        String first = jdbc.queryForObject("SELECT public_id::text FROM reservations ORDER BY starts_at LIMIT 1",
                String.class);
        authed(delete(path("/reservations/" + first + "/participants/me")), member).andExpect(status().isNoContent());
        edit(rule, owner, 5, TODAY.plusDays(17), "[" + q(member) + "," + q(third) + "]").andExpect(status().isOk())
                .andExpect(jsonPath("$.participants.length()").value(2));
        assertThat(attended(member)).isEqualTo(2);
        assertThat(attended(third)).isEqualTo(3);
        assertThat(attended(other)).isZero();

        // 이전 앱(칸 없음)은 그대로 두고, 늘린 회차에는 부원이 들어간다
        edit(rule, owner, 5, TODAY.plusDays(24), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.participants.length()").value(2));
        assertThat(attended(member)).isEqualTo(3);
        assertThat(attended(third)).isEqualTo(4);

        // 담당자가 되면 부원에서 빠지고, 물러난 사람은 저절로 들어가지 않는다
        edit(rule, third, 5, TODAY.plusDays(24), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.participants[*].userId", contains(member.userPublicId().toString())));
        assertThat(attended(third)).isZero();
        assertThat(attended(owner)).isZero();

        // 요일을 바꾸면 시작 전 회차만 새로 만들고, 지난 회차와 그 사람들은 그대로다
        clock.advance(Duration.ofDays(4));
        assertThat(attended(member)).isEqualTo(3);
        edit(rule, third, 3, TODAY.plusDays(24), null).andExpect(status().isOk());
        assertThat(attended(member)).as("남은 수요일 셋").isEqualTo(3);
        assertThat(count("SELECT count(*) FROM reservations WHERE status = 'CONFIRMED' AND starts_at < '"
                + clock.instant() + "'")).isEqualTo(1);
        edit(rule, third, 3, TODAY.plusDays(24), "[]").andExpect(status().isOk())
                .andExpect(jsonPath("$.participants", empty()));
        assertThat(attended(member)).isZero();
        expectProblem(edit(rule, third, 3, TODAY.plusDays(24), "[" + q(login()) + "]"), 404, "MEMBER_NOT_FOUND");
    }

    @Test
    void 나를_차단한_사람은_정기_예약에_새로_넣을_수_없고_이미_있으면_그대로다() throws Exception {
        String room = room("연습실", "AUTO", "");
        String rule = JsonPath.read(recur(owner, room, 5, 19, 21, TODAY.plusDays(10), "[" + q(member) + "]")
                .andReturn().getResponse().getContentAsString(), "$.recurrenceId");
        for (TestTokens.Login blocker : List.of(member, other)) {
            authed(put("/me/blocks/" + owner.userPublicId()), blocker).andExpect(status().is2xxSuccessful());
        }
        expectProblem(recur(owner, room, 6, 19, 21, TODAY.plusDays(10), "[" + q(other) + "]"), 404,
                "MEMBER_NOT_FOUND");
        expectProblem(edit(rule, owner, 5, TODAY.plusDays(10), "[" + q(member) + "," + q(other) + "]"), 404,
                "MEMBER_NOT_FOUND");
        edit(rule, owner, 5, TODAY.plusDays(17), "[" + q(member) + "]").andExpect(status().isOk());
        assertThat(attended(member)).isEqualTo(3);
    }

    @Test
    void 나가거나_탈퇴를_신청하면_정기_예약의_부원에서도_빠진다() throws Exception {
        String room = room("연습실", "AUTO", "");
        // member가 담당, 소유자와 other가 함께 쓴다
        String rule = JsonPath.read(recur(owner, room, 5, 19, 21, TODAY.plusDays(10), "[" + q(other) + "]",
                member).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),
                "$.recurrenceId");
        edit(rule, member, 5, TODAY.plusDays(10), "[" + q(other) + "," + q(owner) + "]").andExpect(status().isOk());
        assertThat(attended(owner)).isEqualTo(2);

        tx.executeWithoutResult(s -> events.publishEvent(new WithdrawalRequested(userId(other), clock.instant())));
        assertThat(ruleMembers()).containsExactly(userId(owner));
        assertThat(attended(other)).isZero();

        // 담당자가 나가면 소유자가 넘겨받고, 함께 쓰는 사람에는 남지 않는다
        authed(delete(path("/members/me")), member).andExpect(status().isNoContent());
        assertThat(ruleMembers()).isEmpty();
        assertThat(attended(owner)).isZero();
        assertThat(count("SELECT count(*) FROM reservations WHERE status = 'CONFIRMED' AND owner_user_id = "
                + userId(owner))).isEqualTo(2);
    }

    @Test
    void 끝났거나_취소한_정기_예약의_부원은_새벽에_지우고_지난_회차는_남긴다() throws Exception {
        String room = room("연습실", "AUTO", "");
        String canceled = JsonPath.read(recur(owner, room, 5, 19, 21, TODAY.plusDays(10), "[" + q(other) + "]")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.recurrenceId");
        recur(owner, room, 4, 19, 21, TODAY.plusDays(10), "[" + q(member) + "]").andExpect(status().isCreated());
        authed(delete(path("/recurring-reservations/" + canceled)), owner).andExpect(status().isNoContent());

        assertThat(cleanup.cleanAll()).isEqualTo(1);
        assertThat(ruleMembers()).containsExactly(userId(member));

        // 마지막 날까지는 남는다
        clock.advance(Duration.ofDays(10));
        assertThat(cleanup.cleanAll()).isZero();
        clock.advance(Duration.ofDays(1));
        assertThat(cleanup.cleanAll()).isEqualTo(1);
        assertThat(ruleMembers()).isEmpty();
        assertThat(count("SELECT count(*) FROM reservation_participants WHERE user_id = " + userId(member))).isEqualTo(2);
    }

    // ── 점검 · 차단 ──

    @Test
    void 차단_메모에도_금칙어를_쓸_수_없다() throws Exception {
        String room = room("연습실", "AUTO", "");
        send(post(path("/resources/" + room + "/blocks")), owner, "{\"startsAt\":\"" + at(1, 15) + "\",\"endsAt\":\""
                + at(1, 16) + "\",\"memo\":\"씨발\"}").andExpect(status().isBadRequest());
    }

    @Test
    void 내_활동의_예약_숫자는_목록처럼_100까지다() throws Exception {
        String room = room("연습실", "AUTO", "");
        reserve(member, room, at(1, 10), at(1, 11), null).andExpect(status().isCreated());
        // 한 시간짜리 확정을 120개로
        jdbc.update("""
                INSERT INTO reservations (public_id, club_id, resource_id, kind, status, owner_user_id, created_by_user_id,
                                          starts_at, ends_at, created_at, updated_at)
                SELECT uuidv7(), club_id, resource_id, kind, status, owner_user_id, created_by_user_id,
                       starts_at + n * interval '1 hour', ends_at + n * interval '1 hour', created_at, updated_at
                FROM reservations, generate_series(1, 119) n
                """);
        authed(get("/me/club-activity"), member).andExpect(jsonPath("$.items[0].upcomingReservations").value(100));
    }

    @Test
    void 점검은_겹친_예약을_확인받고_켜며_같은_줄을_고친다() throws Exception {
        String room = room("연습실", "AUTO", "");
        String soon = id(reserve(member, room, at(0, 15), at(0, 16), "\"participantIds\":[" + q(other) + "]"));
        String later = id(reserve(member, room, at(5, 15), at(5, 16), null));
        expectProblem(maintenance(member, room, "공사", TODAY, "[]"), 403, "FORBIDDEN");
        expectProblem(maintenance(owner, room, "공사", TODAY.minusDays(1), "[]"), 400, "VALIDATION_FAILED");
        expectProblem(maintenance(owner, room, "공사", TODAY.plusDays(367), "[]"), 400, "VALIDATION_FAILED");
        expectProblem(maintenance(owner, room, " ", TODAY, "[]"), 400, "VALIDATION_FAILED");
        expectProblem(maintenance(owner, room, "시바새끼", TODAY, "[]"), 400, "VALIDATION_FAILED");
        expectProblem(maintenance(owner, room, "바닥 공사", TODAY.plusDays(2), "[]"), 409, "BLOCK_OVERLAPS")
                .andExpect(jsonPath("$.reservations[*].reservationId", contains(soon)));
        maintenance(owner, room, "바닥 공사", TODAY.plusDays(2), "[\"" + soon + "\"]").andExpect(status().isNoContent());

        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RESERVATION_CANCELED'"))
                .as("담당자와 함께 쓰는 사람").isEqualTo(2);
        ended(other).andExpect(jsonPath("$.items[0].reservation.endReason").value("BLOCKED"));
        authed(get(path("/resources")), other)
                .andExpect(jsonPath("$.items[0].maintenance.reason").value("바닥 공사"))
                .andExpect(jsonPath("$.items[0].maintenance.startsAt").value(at(0, 10).toString()))
                .andExpect(jsonPath("$.items[0].maintenance.endsOn").value(TODAY.plusDays(2).toString()));
        authed(get(path("/resources/" + room + "/timetable?from=" + TODAY + "&to=" + TODAY)), member)
                .andExpect(jsonPath("$.items[0].kind").value("BLOCK"))
                .andExpect(jsonPath("$.items[0].maintenance").value(true));
        expectProblem(reserve(member, room, at(2, 23), at(3, 0), null), 409, "RESERVATION_CONFLICT");

        // 점검 중이 된 뒤에도 시작은 그대로이고, 늘려서 겹치면 다시 확인받는다. 실패하면 앞의 것이 남는다
        clock.advance(Duration.ofHours(30));
        expectProblem(maintenance(owner, room, "더 걸려요", TODAY.plusDays(6), "[]"), 409, "BLOCK_OVERLAPS")
                .andExpect(jsonPath("$.reservations[*].reservationId", contains(later)));
        authed(get(path("/resources")), other).andExpect(jsonPath("$.items[0].maintenance.reason").value("바닥 공사"));
        expectProblem(maintenance(owner, room, "늦음", TODAY, "[]"), 400, "VALIDATION_FAILED");
        maintenance(owner, room, "더 걸려요", TODAY.plusDays(6), "[\"" + later + "\"]")
                .andExpect(status().isNoContent());
        assertThat(count("SELECT count(*) FROM reservations WHERE maintenance")).isEqualTo(1);
        authed(get(path("/resources")), other)
                .andExpect(jsonPath("$.items[0].maintenance.reason").value("더 걸려요"))
                .andExpect(jsonPath("$.items[0].maintenance.startsAt").value(at(0, 10).toString()));

        expectProblem(authed(delete(path("/resources/" + room + "/maintenance")), member), 403, "FORBIDDEN");
        authed(delete(path("/resources/" + room + "/maintenance")), owner).andExpect(status().isNoContent());
        authed(delete(path("/resources/" + room + "/maintenance")), owner).andExpect(status().isNoContent());
        authed(get(path("/resources")), other).andExpect(jsonPath("$.items[0].maintenance").doesNotExist());
        reserve(member, room, at(2, 23), at(3, 0), null).andExpect(status().isCreated());
        // 끝난 점검이 남아 있어도 다시 켤 수 있다
        maintenance(owner, room, "두 번째", TODAY.plusDays(1), "[]").andExpect(status().isNoContent());
        clock.advance(Duration.ofDays(2));
        maintenance(owner, room, "세 번째", TODAY.plusDays(4), "[]").andExpect(status().isNoContent());
    }

    @Test
    void 점검과_차단은_어느_쪽을_먼저_넣어도_겹치지_않고_차단만_목록에_나온다() throws Exception {
        String room = room("연습실", "AUTO", "");
        String block = id(block(room, at(3, 10), at(3, 12)));
        expectProblem(maintenance(owner, room, "공사", TODAY.plusDays(3), "[]"), 409, "MAINTENANCE_OVERLAPS_BLOCK");
        maintenance(owner, room, "공사", TODAY.plusDays(2), "[]").andExpect(status().isNoContent());
        expectProblem(maintenance(owner, room, "공사", TODAY.plusDays(4), "[]"), 409, "MAINTENANCE_OVERLAPS_BLOCK");
        expectProblem(block(room, at(1, 10), at(1, 12)), 409, "RESERVATION_CONFLICT");

        authed(get(path("/resources/" + room + "/blocks")), owner).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].reservationId", contains(block)));
        expectProblem(authed(get(path("/resources/" + room + "/blocks")), member), 403, "FORBIDDEN");
        authed(delete(path("/resources/" + room + "/blocks/" + block)), owner).andExpect(status().isNoContent());
        authed(get(path("/resources/" + room + "/blocks")), owner).andExpect(jsonPath("$.items", empty()));
    }

    @Test
    void 점검을_동시에_켜도_하나만_남는다() throws Exception {
        String room = room("연습실", "AUTO", "");
        TestTokens.Login fresh = testTokens.again(owner, ClientType.APP);
        try (var pool = Executors.newFixedThreadPool(4)) {
            Callable<Integer> turnOn = () -> mockMvc.perform(put(path("/resources/" + room + "/maintenance"))
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + fresh.accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"reason\":\"공사\",\"endsOn\":\"" + TODAY.plusDays(2) + "\"}"))
                    .andReturn().getResponse().getStatus();
            for (Future<Integer> f : pool.invokeAll(List.of(turnOn, turnOn, turnOn, turnOn))) {
                assertThat(f.get()).isEqualTo(204);
            }
        }
        assertThat(count("SELECT count(*) FROM reservations WHERE maintenance")).isEqualTo(1);
    }

    // ── 권한이 빠지는 것과 겹칠 때 ──

    @Test
    void 강퇴와_겹친_승인_권한자는_운영진만_보는_것을_못_보고_남의_예약을_취소하거나_반납하지_못한다() throws Exception {
        String room = room("연습실", "AUTO", "");
        String reservation = id(reserve(owner, room, at(1, 19), at(1, 21), null));
        kickDuring(get(path("/reservations/recent-decisions")));
        kickDuring(get(path("/reservations/" + reservation)));
        kickDuring(get(path("/resources/" + room + "/blocks")));
        kickDuring(post(path("/reservations/" + reservation + "/cancel")));
        assertThat(count("SELECT count(*) FROM reservations WHERE status = 'CONFIRMED'")).isEqualTo(1);

        String item = item("앰프", "");
        String loan = id(send(post(path("/items/" + item + "/reservations")), owner,
                "{\"startsOn\":\"" + TODAY + "\",\"returnsOn\":\"" + TODAY.plusDays(1) + "\"}"));
        kickDuring(get(path("/items/" + item)));
        kickDuring(get(path("/item-reservations/" + loan)));
        kickDuring(get(path("/item-reservations")));
        kickDuring(post(path("/item-reservations/" + loan + "/return")));
        assertThat(count("SELECT count(*) FROM reservations WHERE status = 'RETURNED'")).isZero();
    }

    /** 승인 권한자를 내보내는 트랜잭션이 끝나기 전에 요청을 보낸다: 처음 검사는 지나고 소속 행에서 기다렸다가 403 */
    private void kickDuring(MockHttpServletRequestBuilder request) throws Exception {
        TestTokens.Login approver = join();
        jdbc.update("""
                INSERT INTO club_role_permissions (role_id, permission)
                SELECT m.role_id, 'RESERVATION_APPROVE' FROM club_memberships m WHERE m.user_id = ?
                ON CONFLICT DO NOTHING
                """, userId(approver));
        String bearer = "Bearer " + testTokens.again(approver, ClientType.APP).accessToken();
        try (var pool = Executors.newSingleThreadExecutor()) {
            Future<ResultActions> sent = tx.execute(s -> {
                try {
                    authed(delete(path("/members/" + approver.userPublicId())), owner)
                            .andExpect(status().isNoContent());
                    Future<ResultActions> f = pool.submit(() -> mockMvc.perform(
                            request.header(HttpHeaders.AUTHORIZATION, bearer)));
                    Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> count(
                            "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() "
                                    + "AND wait_event_type = 'Lock'") > 0);
                    return f;
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            expectProblem(sent.get(), 403, "FORBIDDEN");
        }
    }

    // ── 예약 가능 시간 · 물품 장소 ──

    @Test
    void 예약_가능_시간을_벗어나면_막고_승인_권한자는_예외다() throws Exception {
        String day = room("낮", "AUTO", ",\"openHours\":{\"openHour\":9,\"closeHour\":22}");
        reserve(member, day, at(1, 9), at(1, 10), null).andExpect(status().isCreated());
        reserve(member, day, at(1, 20), at(1, 22), null).andExpect(status().isCreated());
        expectProblem(reserve(member, day, at(2, 8), at(2, 10), null), 400, "RESERVATION_OUTSIDE_HOURS");
        expectProblem(reserve(member, day, at(2, 21), at(2, 23), null), 400, "RESERVATION_OUTSIDE_HOURS");
        reserve(owner, day, at(2, 21), at(2, 23), null).andExpect(status().isCreated());
        recur(owner, day, 5, 22, 24, TODAY.plusDays(10), "[]", member).andExpect(status().isCreated());

        String night = room("밤", "AUTO", ",\"openHours\":{\"openHour\":18,\"closeHour\":2}");
        reserve(member, night, at(1, 23), at(2, 2), null).andExpect(status().isCreated());
        expectProblem(reserve(member, night, at(3, 1), at(3, 3), null), 400, "RESERVATION_OUTSIDE_HOURS");
        expectProblem(reserve(member, night, at(3, 17), at(3, 19), null), 400, "RESERVATION_OUTSIDE_HOURS");

        // 이전 앱(칸 없음)이 고쳐도 지금 값을 지키고, 0과 24로 제한을 없앤다
        send(put(path("/resources/" + night)), owner, roomJson("밤", "AUTO", "")).andExpect(status().isOk())
                .andExpect(jsonPath("$.openHour").value(18)).andExpect(jsonPath("$.closeHour").value(2));
        send(put(path("/resources/" + night)), owner,
                roomJson("밤", "AUTO", ",\"openHours\":{\"openHour\":0,\"closeHour\":24}")).andExpect(status().isOk());
        reserve(member, night, at(3, 12), at(3, 13), null).andExpect(status().isCreated());
        for (String bad : List.of("{\"openHour\":9,\"closeHour\":9}", "{\"openHour\":24,\"closeHour\":9}",
                "{\"openHour\":9}", "{\"openHour\":9,\"closeHour\":0}")) {
            expectProblem(send(put(path("/resources/" + night)), owner,
                    roomJson("밤", "AUTO", ",\"openHours\":" + bad)), 400, "VALIDATION_FAILED");
        }
    }

    @Test
    void 물품의_장소는_보낸_때만_바뀐다() throws Exception {
        String item = item("앰프", ",\"places\":{\"storage\":\"동방 캐비닛\",\"pickup\":\"학생회관 1층\"}");
        expectPlaces(item, "동방 캐비닛", "학생회관 1층");
        send(put(path("/items/" + item)), owner, itemJson("앰프 2", "")).andExpect(status().isNoContent());
        expectPlaces(item, "동방 캐비닛", "학생회관 1층");
        send(put(path("/items/" + item)), owner, itemJson("앰프", ",\"places\":{\"storage\":\"창고\"}"))
                .andExpect(status().isNoContent());
        authed(get(path("/items/" + item)), member).andExpect(jsonPath("$.item.storagePlace").value("창고"))
                .andExpect(jsonPath("$.item.pickupPlace").doesNotExist());
        expectProblem(send(put(path("/items/" + item)), owner,
                itemJson("앰프", ",\"places\":{\"storage\":\"시바새끼\"}")), 400, "VALIDATION_FAILED");
    }

    // ── 순서 ──

    @Test
    void 공간과_물품의_순서를_따로_정하고_새로_만든_것은_맨_뒤에_온다() throws Exception {
        String a = room("가", "AUTO", "");
        String b = room("나", "AUTO", "");
        for (String name : List.of("마이크", "스피커")) {
            send(post(path("/items")), owner, "{\"name\":\"" + name + "\",\"approvalMode\":\"AUTO\"}")
                    .andExpect(status().isCreated());
        }
        List<String> items = jdbc.queryForList(
                "SELECT public_id::text FROM resources WHERE kind = 'ITEM' ORDER BY id DESC", String.class);

        expectProblem(send(put(path("/resources/order")), member, order("resourceIds", b, a)), 403, "FORBIDDEN");
        send(put(path("/resources/order")), owner, order("resourceIds", b, a)).andExpect(status().isNoContent());
        send(put(path("/items/order")), owner, order("itemIds", items.get(0), items.get(1)))
                .andExpect(status().isNoContent());
        String c = room("0번", "AUTO", "");

        authed(get(path("/resources")), member).andExpect(jsonPath("$.reorderable").value(true))
                .andExpect(jsonPath("$.items[*].resourceId").value(org.hamcrest.Matchers.contains(b, a, c)));
        authed(get(path("/items")), member).andExpect(jsonPath("$.reorderable").value(true))
                .andExpect(jsonPath("$.items[*].name").value(org.hamcrest.Matchers.contains("스피커", "마이크")));

        // 빠졌거나 겹치거나 다른 종류면 바꾸지 않는다
        for (String bad : List.of(order("resourceIds", a, b), order("resourceIds", a, a, b),
                order("resourceIds", a, b, items.get(0)))) {
            expectProblem(send(put(path("/resources/order")), owner, bad), 409, "RESOURCES_CHANGED");
        }
    }

    private static String order(String key, String... ids) {
        return "{\"" + key + "\":[\"" + String.join("\",\"", ids) + "\"]}";
    }

    // ── 예약이 열리는 방식 ──

    @Test
    void 일_년까지_열어_둘_수_있다() throws Exception {
        String room = room("연습실", "AUTO", "");
        String year = roomJson("연습실", "AUTO", ",\"opening\":{}").replace(":14", ":365");
        send(put(path("/resources/" + room)), owner, year).andExpect(status().isOk())
                .andExpect(jsonPath("$.bookableUntil").value(TODAY.plusDays(364).toString()));
        reserve(member, room, at(300, 10), at(300, 11), null).andExpect(status().isCreated());
        expectProblem(reserve(member, room, at(365, 10), at(365, 11), null), 400, "OUTSIDE_BOOKING_WINDOW");
        expectProblem(send(put(path("/resources/" + room)), owner, year.replace(":365", ":366")), 400,
                "VALIDATION_FAILED");
    }

    @Test
    void 매주_열리는_공간은_여는_요일부터_기간만큼만_예약된다() throws Exception {
        // 오늘은 화요일. 수요일마다 14일씩: 지난 수요일(11/25)부터 12/8까지
        String room = room("연습실", "AUTO", ",\"opening\":{\"weekday\":3}");
        authed(get(path("/resources")), member).andExpect(jsonPath("$.items[0].bookingOpenWeekday").value(3))
                .andExpect(jsonPath("$.items[0].bookableUntil").value(TODAY.plusDays(7).toString()));
        reserve(member, room, at(7, 23), at(8, 0), null).andExpect(status().isCreated());
        expectProblem(reserve(member, room, at(8, 0), at(8, 1), null), 400, "OUTSIDE_BOOKING_WINDOW");
        // 추천도 같은 날까지: 7일 뒤 같은 시각이 그날 안이고 남은 시간이 없으면 없다
        slots(member, room, at(8, 23), 1).andExpect(jsonPath("$.items.length()").value(0));
        slots(owner, room, at(8, 23), 1).andExpect(jsonPath("$.items.length()").value(1));
        // 승인 권한자는 기간과 관계없다
        reserve(owner, room, at(20, 10), at(20, 11), null).andExpect(status().isCreated());

        // 화요일 밤까지 그대로이고 수요일 0시에 한 번에 열린다
        clock.advance(Duration.ofHours(15).minusSeconds(1));
        relogin();
        expectProblem(reserve(member, room, at(8, 0), at(8, 1), null), 400, "OUTSIDE_BOOKING_WINDOW");
        clock.advance(Duration.ofSeconds(1));
        authed(get(path("/resources")), member)
                .andExpect(jsonPath("$.items[0].bookableUntil").value(TODAY.plusDays(14).toString()));
        reserve(member, room, at(14, 10), at(14, 11), null).andExpect(status().isCreated());
        expectProblem(reserve(member, room, at(15, 10), at(15, 11), null), 400, "OUTSIDE_BOOKING_WINDOW");
    }

    @Test
    void 열리는_방식을_안_보내면_지금_값이고_요일을_비우면_매일이다() throws Exception {
        String room = room("연습실", "AUTO", "");
        String path = path("/resources/" + room);
        authed(get(path("/resources")), member).andExpect(jsonPath("$.items[0].bookingOpenWeekday").doesNotExist())
                .andExpect(jsonPath("$.items[0].bookableUntil").value(TODAY.plusDays(13).toString()));
        // 여는 요일이 오늘
        send(put(path), owner, roomJson("연습실", "AUTO", ",\"opening\":{\"weekday\":2}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.bookableUntil").value(TODAY.plusDays(13).toString()));
        // 이 칸을 모르는 이전 앱이 고쳐도 남는다
        send(put(path), owner, roomJson("큰 연습실", "AUTO", "")).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("큰 연습실"))
                .andExpect(jsonPath("$.bookingOpenWeekday").value(2));
        // 매주면 7일부터, 요일은 1~7
        String short6 = roomJson("연습실", "AUTO", "").replace("\"bookingWindowDays\":14", "\"bookingWindowDays\":6");
        expectProblem(send(put(path), owner, short6), 400, "VALIDATION_FAILED");
        expectProblem(send(put(path), owner, roomJson("연습실", "AUTO", ",\"opening\":{\"weekday\":8}")), 400,
                "VALIDATION_FAILED");
        send(put(path), owner, short6.replace("}", ",\"opening\":{}}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingOpenWeekday").doesNotExist())
                .andExpect(jsonPath("$.bookableUntil").value(TODAY.plusDays(5).toString()));
    }

    // ── 내 동아리 목록의 승인 대기와 마지막 활동 ──

    @Test
    void 승인_대기는_내_권한으로_처리할_수_있는_것만_더한다() throws Exception {
        String room = room("연습실", "APPROVAL", "");
        String item = item("스피커", "");
        jdbc.update("UPDATE resources SET approval_mode = 'APPROVAL' WHERE public_id = ?::uuid", item);
        waiting(owner, 0);
        waiting(member, null);
        reserve(member, room, at(0, 10), at(0, 11), null).andExpect(status().isCreated());
        reserve(member, room, at(1, 10), at(1, 11), null).andExpect(status().isCreated());
        send(post(path("/items/" + item + "/reservations")), member,
                "{\"startsOn\":\"" + TODAY + "\",\"returnsOn\":\"" + TODAY + "\"}").andExpect(status().isCreated());
        TestTokens.Login applicant = login();
        apply(applicant, clock.instant());
        apply(login(), clock.instant().minus(Duration.ofDays(31)));
        waiting(owner, 4);
        waiting(member, null);
        waiting(applicant, null);

        // 예약 승인만 있는 역할은 가입 신청을 세지 않는다
        jdbc.update("""
                INSERT INTO club_role_permissions (role_id, permission)
                SELECT m.role_id, 'RESERVATION_APPROVE' FROM club_memberships m WHERE m.user_id = ?
                """, userId(other));
        waiting(other, 3);
        // 시작한 연습실 대기는 빠지고, 오늘 빌리는 물품은 그날이 끝날 때까지 남는다
        clock.advance(Duration.ofHours(2));
        relogin();
        waiting(other, 2);
        waiting(owner, 3);
        // 가입 신청만 볼 수 있으면 예약은 세지 않는다
        jdbc.update("UPDATE club_role_permissions SET permission = 'MEMBER_MANAGE' WHERE permission = 'RESERVATION_APPROVE' "
                + "AND role_id = (SELECT role_id FROM club_memberships WHERE user_id = ?)", userId(other));
        waiting(other, 1);
    }

    @Test
    void 소유자는_역할에_권한이_하나도_없어도_승인_대기를_센다() throws Exception {
        reserve(member, room("연습실", "APPROVAL", ""), at(1, 10), at(1, 11), null).andExpect(status().isCreated());
        apply(login(), clock.instant());
        jdbc.update("DELETE FROM club_role_permissions WHERE role_id = "
                + "(SELECT role_id FROM club_memberships WHERE user_id = ?)", userId(owner));
        waiting(owner, 2);
    }

    @Test
    void 연습실_예약과_정기_예약은_활동이고_물품과_회차와_차단은_아니다() throws Exception {
        String room = room("연습실", "AUTO", "");
        String item = item("스피커", "");
        jdbc.update("UPDATE clubs SET created_at = '2026-01-01T00:00:00Z'");
        lastActive("2026-01-01T00:00:00Z");
        block(room, at(3, 10), at(3, 11)).andExpect(status().isCreated());
        send(post(path("/items/" + item + "/reservations")), member,
                "{\"startsOn\":\"" + TODAY + "\",\"returnsOn\":\"" + TODAY + "\"}").andExpect(status().isCreated());
        lastActive("2026-01-01T00:00:00Z");

        reserve(member, room, at(1, 10), at(1, 11), null).andExpect(status().isCreated());
        lastActive("2026-12-01T00:00:00Z");
        clock.advance(Duration.ofMinutes(10));
        recur(owner, room, 6, 10, 11, TODAY.plusDays(30), "[]").andExpect(status().isCreated());
        lastActive("2026-12-01T00:10:00Z");
        // 새벽 작업이 만든 회차
        jdbc.update("UPDATE reservations SET created_at = '2026-12-01T00:10:30Z' WHERE recurrence_id IS NOT NULL");
        clock.advance(Duration.ofMinutes(5));
        lastActive("2026-12-01T00:10:00Z");
    }

    private void lastActive(String expected) throws Exception {
        authed(get("/me/clubs"), member).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].lastActiveAt").value(expected));
    }

    private void waiting(TestTokens.Login who, Integer expected) throws Exception {
        var count = jsonPath("$.items[0].pendingApprovals");
        authed(get("/me/clubs"), who).andExpect(status().isOk())
                .andExpect(expected == null ? count.doesNotExist() : count.value(expected));
    }

    private void apply(TestTokens.Login who, Instant appliedAt) {
        jdbc.update("INSERT INTO club_memberships (club_id, user_id, status, applied_at) "
                + "SELECT id, ?, 'PENDING', ? FROM clubs WHERE public_id = ?::uuid", userId(who),
                Timestamp.from(appliedAt), club);
    }

    /** 시계를 옮기면 접근 토큰(30분)이 끝난다 */
    private void relogin() {
        owner = testTokens.again(owner, ClientType.APP);
        member = testTokens.again(member, ClientType.APP);
        other = testTokens.again(other, ClientType.APP);
    }

    // ── 도우미 ──

    private void expectPlaces(String item, String storage, String pickup) throws Exception {
        authed(get(path("/items/" + item)), member).andExpect(jsonPath("$.item.storagePlace").value(storage))
                .andExpect(jsonPath("$.item.pickupPlace").value(pickup));
    }

    private void assertReason(TestTokens.Login viewer, String reservation, String expected) throws Exception {
        ResultActions result = detail(viewer, reservation).andExpect(status().isOk());
        if (expected == null) {
            result.andExpect(jsonPath("$.reservation.rejectReason").doesNotExist());
        } else {
            result.andExpect(jsonPath("$.reservation.rejectReason").value(expected));
        }
    }

    private ResultActions detail(TestTokens.Login viewer, String reservation) throws Exception {
        return authed(get(path("/reservations/" + reservation)), viewer);
    }

    private ResultActions reject(String reservation, String body) throws Exception {
        return send(post(path("/reservations/" + reservation + "/reject")), owner, body);
    }

    private ResultActions mine(TestTokens.Login who, String type) throws Exception {
        return authed(get(path("/reservations/mine?type=" + type)), who);
    }

    private ResultActions ended(TestTokens.Login who) throws Exception {
        return mine(who, "ENDED").andExpect(status().isOk());
    }

    private ResultActions partners(TestTokens.Login who) throws Exception {
        return authed(get(path("/members/recent-partners")), who).andExpect(status().isOk());
    }

    private ResultActions slots(TestTokens.Login who, String room, Instant startsAt, int hours) throws Exception {
        return authed(get(path("/free-slots?resourceId=" + room + "&startsAt=" + startsAt + "&hours=" + hours)), who);
    }

    private ResultActions maintenance(TestTokens.Login who, String room, String reason, LocalDate endsOn,
            String cancel) throws Exception {
        return send(put(path("/resources/" + room + "/maintenance")), who, "{\"reason\":\"" + reason
                + "\",\"endsOn\":\"" + endsOn + "\",\"cancelReservationIds\":" + cancel + "}");
    }

    private ResultActions block(String room, Instant startsAt, Instant endsAt) throws Exception {
        return send(post(path("/resources/" + room + "/blocks")), owner,
                "{\"startsAt\":\"" + startsAt + "\",\"endsAt\":\"" + endsAt + "\"}");
    }

    private ResultActions reserve(TestTokens.Login who, String room, Instant startsAt, Instant endsAt, String extra)
            throws Exception {
        return send(post(path("/reservations")), who, "{\"resourceId\":\"" + room + "\",\"startsAt\":\"" + startsAt
                + "\",\"endsAt\":\"" + endsAt + "\"" + (extra == null ? "" : "," + extra) + "}");
    }

    private ResultActions recur(TestTokens.Login who, String room, int weekday, int from, int to, LocalDate endsOn,
            String participants) throws Exception {
        return recur(who, room, weekday, from, to, endsOn, participants, owner);
    }

    private ResultActions recur(TestTokens.Login who, String room, int weekday, int from, int to, LocalDate endsOn,
            String participants, TestTokens.Login inCharge) throws Exception {
        return send(post(path("/recurring-reservations")), who, "{\"resourceId\":\"" + room
                + "\",\"name\":\"정기 연습\",\"weekday\":" + weekday + ",\"startHour\":" + from + ",\"endHour\":" + to
                + ",\"startsOn\":\"" + TODAY + "\",\"endsOn\":\"" + endsOn + "\",\"ownerId\":" + q(inCharge)
                + ",\"participantIds\":" + participants + "}");
    }

    private ResultActions edit(String rule, TestTokens.Login inCharge, int weekday, LocalDate endsOn,
            String participants) throws Exception {
        return send(put(path("/recurring-reservations/" + rule)), owner, "{\"name\":\"정기 연습\",\"weekday\":"
                + weekday + ",\"startHour\":19,\"endHour\":21,\"endsOn\":\"" + endsOn + "\",\"ownerId\":" + q(inCharge)
                + (participants == null ? "" : ",\"participantIds\":" + participants) + "}");
    }

    /** 시작 전 확정 회차 중 함께 쓰는 사람으로 들어 있는 수 */
    private long attended(TestTokens.Login who) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM reservation_participants p JOIN reservations r ON r.id = p.reservation_id
                WHERE p.user_id = ? AND r.status = 'CONFIRMED' AND r.starts_at > ?
                """, Long.class, userId(who), Timestamp.from(clock.instant()));
    }

    private List<Long> ruleMembers() {
        return jdbc.queryForList("SELECT user_id FROM recurring_reservation_members ORDER BY user_id", Long.class);
    }

    private String room(String name, String mode, String extra) throws Exception {
        return JsonPath.read(send(post(path("/resources")), owner, roomJson(name, mode, extra))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.resourceId");
    }

    private static String roomJson(String name, String mode, String extra) {
        return "{\"name\":\"" + name + "\",\"approvalMode\":\"" + mode
                + "\",\"bookingWindowDays\":14,\"returnRecordEnabled\":false" + extra + "}";
    }

    private String item(String name, String extra) throws Exception {
        String location = send(post(path("/items")), owner, itemJson(name, extra)).andExpect(status().isCreated())
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        return location.substring(location.lastIndexOf('/') + 1);
    }

    private static String itemJson(String name, String extra) {
        return "{\"name\":\"" + name + "\",\"approvalMode\":\"APPROVAL\"" + extra + "}";
    }

    private TestTokens.Login join() {
        TestTokens.Login login = login();
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                SELECT c.id, ?, 'ACTIVE', r.id, ? FROM clubs c JOIN club_roles r ON r.club_id = c.id
                WHERE c.public_id = ?::uuid AND r.name = '멤버'
                """, userId(login), Timestamp.from(clock.instant()), club);
        return login;
    }

    private String path(String rest) {
        return "/clubs/" + club + rest;
    }

    private static String q(TestTokens.Login login) {
        return "\"" + login.userPublicId() + "\"";
    }

    private static Object[] uuids(TestTokens.Login... logins) {
        return Arrays.stream(logins).map(l -> l.userPublicId().toString()).collect(Collectors.toList()).toArray();
    }

    static Instant at(int days, int hour) {
        return SceneTime.startOf(TODAY.plusDays(days)).plusSeconds(hour * 3600L);
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),
                "$.reservationId");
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

    private ResultActions send(MockHttpServletRequestBuilder request, TestTokens.Login login, String body)
            throws Exception {
        return authed(request.contentType(MediaType.APPLICATION_JSON).content(body), login);
    }

    /** 시계를 옮기면 토큰이 만료되므로 늘 새로 받는다 */
    private ResultActions authed(MockHttpServletRequestBuilder request, TestTokens.Login login) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION,
                "Bearer " + testTokens.again(login, ClientType.APP).accessToken()));
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
    }
}
