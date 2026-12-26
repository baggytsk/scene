package scene.reservation;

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
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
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
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 연습 공간 · 예약 · 차단 시간. 진짜 토큰 · 필터 체인 · DB, 시계는 2026-12-01 09:00(서울) 고정 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class ReservationApiTest {

    /** 시계 기준 날짜 (서울) */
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

    // ── 공간 ──

    @Test
    void 공간을_만들고_고치고_목록을_보며_이름은_동아리_안에서_겹치지_않는다() throws Exception {
        Club c = club();
        String resource = resource(c, "B연습실", "APPROVAL", null);
        resource(c, "A연습실", "AUTO", 2);

        authed(get(c.path("/resources")), c.member)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].name").value("A연습실"))
                .andExpect(jsonPath("$.items[0].maxHours").value(2))
                .andExpect(jsonPath("$.items[1].approvalMode").value("APPROVAL"))
                .andExpect(jsonPath("$.items[1].bookingWindowDays").value(14));
        expectProblem(authed(post(c.path("/resources")).contentType(MediaType.APPLICATION_JSON)
                .content(resourceJson("a연습실", "AUTO", null)), c.owner), 409, "RESOURCE_NAME_TAKEN");
        expectProblem(authed(post(c.path("/resources")).contentType(MediaType.APPLICATION_JSON)
                .content(resourceJson("C연습실", "AUTO", null)), c.member), 403, "FORBIDDEN");

        authed(put(c.path("/resources/" + resource)).contentType(MediaType.APPLICATION_JSON)
                .content(resourceJson("큰 연습실", "AUTO", 3)), c.owner)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("큰 연습실"))
                .andExpect(jsonPath("$.approvalMode").value("AUTO"))
                .andExpect(jsonPath("$.maxHours").value(3));

        TestTokens.Login stranger = login();
        expectProblem(authed(get(c.path("/resources")), stranger), 403, "FORBIDDEN");
        expectProblem(authed(get("/clubs/" + UUID.randomUUID() + "/resources"), stranger), 404, "CLUB_NOT_FOUND");
    }

    // ── 주의사항 동의 · 예약 제목 · 함께 쓰기 ──

    @Test
    void 동의가_필요한_공간은_지금_주의사항에_동의해야_예약되고_동의한_글을_남긴다() throws Exception {
        Club c = club();
        String room = noticeRoom(c, "신발을 벗어 주세요", "true");
        String hash = noticeHash(c);

        expectProblem(reserve(c, c.member, room, at(1, 19), at(1, 20)), 400, "RESERVATION_NOTICE_REQUIRED");
        expectProblem(reserveExtra(c, c.member, room, at(1, 19), at(1, 20), "\"agreedNoticeHash\":\"" + "0".repeat(64)
                + "\""), 409, "RESERVATION_NOTICE_CHANGED");
        reserveExtra(c, c.member, room, at(1, 19), at(1, 20), "\"agreedNoticeHash\":\"" + hash + "\"")
                .andExpect(status().isCreated());
        assertThat(count("SELECT count(*) FROM reservations WHERE notice_agreed_at IS NOT NULL AND notice_agreed_hash = "
                + "encode(sha256(convert_to('신발을 벗어 주세요', 'UTF8')), 'hex')")).isEqualTo(1);

        // 승인 권한자에게는 묻지 않고 기록도 없다
        reserve(c, c.owner, room, at(1, 21), at(1, 22)).andExpect(status().isCreated());
        assertThat(count("SELECT count(*) FROM reservations WHERE notice_agreed_at IS NOT NULL")).isEqualTo(1);

        // 글이 바뀌면 앞서 본 글로는 예약할 수 없다
        putRoom(c, room, "\"notice\":\"음식 금지\",\"noticeConsentRequired\":true").andExpect(status().isOk());
        expectProblem(reserveExtra(c, c.member, room, at(2, 19), at(2, 20), "\"agreedNoticeHash\":\"" + hash + "\""),
                409, "RESERVATION_NOTICE_CHANGED");
    }

    @Test
    void 이전_앱이_공간을_고치면_동의_설정을_지키고_주의사항을_지우면_꺼진다() throws Exception {
        Club c = club();
        String room = noticeRoom(c, "신발을 벗어 주세요", "true");

        putRoom(c, room, "\"notice\":\"신발을 벗어 주세요\"").andExpect(status().isOk())
                .andExpect(jsonPath("$.noticeConsentRequired").value(true))
                .andExpect(jsonPath("$.noticeHash").isNotEmpty());
        putRoom(c, room, "\"notice\":\" \",\"noticeConsentRequired\":true").andExpect(status().isOk())
                .andExpect(jsonPath("$.noticeConsentRequired").value(false))
                .andExpect(jsonPath("$.noticeHash").doesNotExist());
        // 지운 뒤 글만 다시 써도 저절로 켜지지 않는다
        putRoom(c, room, "\"notice\":\"새 글\"").andExpect(status().isOk())
                .andExpect(jsonPath("$.noticeConsentRequired").value(false));
        reserve(c, c.member, room, at(1, 19), at(1, 20)).andExpect(status().isCreated());
        assertThat(count("SELECT count(*) FROM reservations WHERE notice_agreed_at IS NOT NULL")).isZero();
    }

    @Test
    void 함께_써도_된다는_예약은_표시만_되고_겹치는_예약은_그대로_막는다() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "AUTO", null);
        String created = id(reserveExtra(c, c.member, room, at(1, 19), at(1, 21), "\"openToShare\":true")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.openToShare").value(true)));
        reserve(c, c.member, room, at(1, 21), at(1, 22)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.openToShare").value(false));

        expectProblem(reserveExtra(c, c.join("멤버"), room, at(1, 20), at(1, 22), "\"openToShare\":true"), 409,
                "RESERVATION_CONFLICT");
        authed(get(c.path("/resources/" + room + "/timetable?from=" + TODAY.plusDays(1) + "&to=" + TODAY.plusDays(1))),
                c.member).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].openToShare").value(true))
                .andExpect(jsonPath("$.items[1].openToShare").value(false));
        authed(get(c.path("/reservations/" + created)), c.member).andExpect(status().isOk())
                .andExpect(jsonPath("$.reservation.openToShare").value(true));
        authed(get("/me/reservations"), c.member).andExpect(status().isOk());
    }

    @Test
    void 예약_제목은_금칙어를_막는다() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "AUTO", null);
        expectProblem(reserveExtra(c, c.member, room, at(1, 19), at(1, 20), "\"memo\":\"시바새끼\""), 400,
                "VALIDATION_FAILED");
        reserveExtra(c, c.member, room, at(1, 19), at(1, 20), "\"memo\":\" 정기공연 연습 \"")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.memo").value("정기공연 연습"));
    }

    // ── 승인 필요 공간 ──

    @Test
    void 승인하면_확정되고_겹치는_대기는_자동_거절된다() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "APPROVAL", null);
        TestTokens.Login other = c.join("멤버");

        String mine = reserve(c, c.member, room, at(1, 19), at(1, 21))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.mine").value(true))
                .andReturn().getResponse().getContentAsString();
        String mineId = JsonPath.read(mine, "$.reservationId");
        String otherId = id(reserve(c, other, room, at(1, 20), at(1, 22)).andExpect(status().isCreated()));
        expectProblem(reserve(c, c.member, room, at(1, 20), at(1, 21)), 409, "RESERVATION_DUPLICATE_PENDING");
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RESERVATION_REQUESTED'")).isEqualTo(2);

        authed(post(c.path("/reservations/" + mineId + "/approve")), c.owner)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.mine").value(false));
        assertThat(jdbc.queryForObject("SELECT status || ':' || end_reason FROM reservations WHERE public_id = ?::uuid",
                String.class, otherId)).isEqualTo("REJECTED:OVERLAPPED");
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RESERVATION_CONFIRMED'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RESERVATION_REJECTED'")).isEqualTo(1);

        expectProblem(authed(post(c.path("/reservations/" + mineId + "/approve")), c.owner), 409,
                "RESERVATION_STATE_CHANGED");
        expectProblem(authed(post(c.path("/reservations/" + otherId + "/approve")), c.owner), 409,
                "RESERVATION_STATE_CHANGED");
        expectProblem(reserve(c, other, room, at(1, 20), at(1, 21)), 409, "RESERVATION_CONFLICT");
        expectProblem(authed(post(c.path("/reservations/" + mineId + "/approve")), c.member), 403, "FORBIDDEN");

        // 반열린 구간: 확정 19~21 바로 뒤 21~22는 된다
        reserve(c, other, room, at(1, 21), at(1, 22)).andExpect(status().isCreated());

        authed(get(c.path("/resources/" + room + "/timetable?from=" + TODAY.plusDays(1) + "&to="
                + TODAY.plusDays(1))), other)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].status").value("CONFIRMED"))
                .andExpect(jsonPath("$.items[0].owner.userId").value(c.member.userPublicId().toString()))
                .andExpect(jsonPath("$.items[0].startsAt").value(at(1, 19).toString()))
                .andExpect(jsonPath("$.items[1].status").value("PENDING"));
        expectProblem(authed(get(c.path("/resources/" + room + "/timetable?from=" + TODAY + "&to="
                + TODAY.plusDays(31))), other), 400, "VALIDATION_FAILED");
    }

    @Test
    void 거절_취소와_권한() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "APPROVAL", null);
        TestTokens.Login other = c.join("멤버");
        TestTokens.Login viewer = c.join("뷰어");

        String first = id(reserve(c, c.member, room, at(1, 10), at(1, 11)));
        authed(post(c.path("/reservations/" + first + "/reject")), c.owner)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.endReason").value("REJECTED_BY_APPROVER"));

        String second = id(reserve(c, c.member, room, at(1, 12), at(1, 13)));
        expectProblem(authed(post(c.path("/reservations/" + second + "/cancel")), other), 403, "FORBIDDEN");
        authed(post(c.path("/reservations/" + second + "/cancel")), c.member)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.endReason").value("CANCELED_BY_OWNER"));
        expectProblem(authed(post(c.path("/reservations/" + second + "/cancel")), c.member), 409,
                "RESERVATION_STATE_CHANGED");

        String third = id(reserve(c, c.member, room, at(1, 14), at(1, 15)));
        authed(post(c.path("/reservations/" + third + "/cancel")), c.owner)
                .andExpect(jsonPath("$.endReason").value("CANCELED_BY_APPROVER"));
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RESERVATION_CANCELED'")).isEqualTo(1);

        expectProblem(reserve(c, viewer, room, at(1, 16), at(1, 17)), 403, "FORBIDDEN");
        expectProblem(authed(post(c.path("/reservations/" + UUID.randomUUID() + "/cancel")), c.member), 404,
                "RESERVATION_NOT_FOUND");

        // 시작이 지난 대기는 승인하지 못한다 (일괄 처리 전에도)
        String late = id(reserve(c, c.member, room, at(0, 10), at(0, 11)));
        jdbc.update("UPDATE reservations SET starts_at = ?::timestamptz - interval '1 hour', "
                + "ends_at = ?::timestamptz WHERE public_id = ?::uuid",
                MutableClock.BASE.toString(), MutableClock.BASE.toString(), late);
        expectProblem(authed(post(c.path("/reservations/" + late + "/approve")), c.owner), 409,
                "RESERVATION_STATE_CHANGED");
    }

    // ── 시간 규칙 ──

    @Test
    void 정시_칸_지난_시각_24시간_공간_최대_시간과_예약_기간() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "AUTO", 2);

        expectProblem(reserve(c, c.member, room, at(1, 10).plusSeconds(1800), at(1, 12)), 400, "VALIDATION_FAILED");
        expectProblem(reserve(c, c.member, room, at(1, 12), at(1, 10)), 400, "VALIDATION_FAILED");
        expectProblem(reserve(c, c.member, room, at(0, 8), at(0, 10)), 400, "RESERVATION_IN_PAST");
        expectProblem(reserve(c, c.member, room, at(1, 10), at(1, 13)), 400, "RESERVATION_TOO_LONG");
        expectProblem(reserve(c, c.member, room, at(14, 10), at(14, 11)), 400, "OUTSIDE_BOOKING_WINDOW");
        // 오늘을 넣어 14일
        reserve(c, c.member, room, at(13, 10), at(13, 11)).andExpect(status().isCreated());

        // 예약 승인 권한자는 공간 최대 시간 · 예약 기간 예외, 24시간은 모두
        reserve(c, c.owner, room, at(2, 10), at(2, 15)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
        reserve(c, c.owner, room, at(30, 10), at(30, 11)).andExpect(status().isCreated());
        expectProblem(reserve(c, c.owner, room, at(3, 0), at(4, 1)), 400, "RESERVATION_TOO_LONG");
    }

    @Test
    void 대리_예약은_예약_승인_권한자만_하고_담당자에게_알린다() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "APPROVAL", null);
        TestTokens.Login other = c.join("멤버");

        expectProblem(reserve(c, c.member, room, at(1, 10), at(1, 11), other.userPublicId()), 403, "FORBIDDEN");
        expectProblem(reserve(c, c.owner, room, at(1, 10), at(1, 11), UUID.randomUUID()), 404, "MEMBER_NOT_FOUND");
        reserve(c, c.owner, room, at(1, 10), at(1, 11), other.userPublicId())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.owner.userId").value(other.userPublicId().toString()));
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RESERVATION_CONFIRMED'")).isEqualTo(1);
    }

    @Test
    void 바로_확정_공간은_권한자에게_알림만_간다() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "AUTO", null);
        reserve(c, c.member, room, at(1, 10), at(1, 11))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RESERVATION_AUTO_CONFIRMED'"))
                .isEqualTo(1);
        expectProblem(reserve(c, c.join("멤버"), room, at(1, 10), at(1, 12)), 409, "RESERVATION_CONFLICT");
    }

    // ── 차단 시간 ──

    @Test
    void 차단은_겹치는_확정을_보여주고_확인하면_취소한_뒤_넣는다() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "APPROVAL", null);
        TestTokens.Login other = c.join("멤버");
        String confirmed = id(reserve(c, c.owner, room, at(1, 10), at(1, 12), c.member.userPublicId()));
        String pending = id(reserve(c, other, room, at(1, 12), at(1, 13)));

        String body = blockJson(at(1, 9), at(1, 18), List.of());
        expectProblem(authed(post(c.path("/resources/" + room + "/blocks")).contentType(MediaType.APPLICATION_JSON)
                .content(body), c.owner), 409, "BLOCK_OVERLAPS")
                .andExpect(jsonPath("$.reservations.length()").value(1))
                .andExpect(jsonPath("$.reservations[0].reservationId").value(confirmed));

        // 그사이 새 확정이 생기면 다시 409
        String added = id(reserve(c, c.owner, room, at(1, 16), at(1, 17), other.userPublicId()));
        expectProblem(authed(post(c.path("/resources/" + room + "/blocks")).contentType(MediaType.APPLICATION_JSON)
                .content(blockJson(at(1, 9), at(1, 18), List.of(confirmed))), c.owner), 409, "BLOCK_OVERLAPS")
                .andExpect(jsonPath("$.reservations.length()").value(2));

        String block = id(authed(post(c.path("/resources/" + room + "/blocks")).contentType(MediaType.APPLICATION_JSON)
                .content(blockJson(at(1, 9), at(1, 18), List.of(confirmed, added))), c.owner)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("BLOCK"))
                .andExpect(jsonPath("$.owner").doesNotExist()));
        assertThat(stateOf(confirmed)).isEqualTo("CANCELED:BLOCKED");
        assertThat(stateOf(added)).isEqualTo("CANCELED:BLOCKED");
        assertThat(stateOf(pending)).isEqualTo("REJECTED:OVERLAPPED");
        expectProblem(reserve(c, other, room, at(1, 17), at(1, 18)), 409, "RESERVATION_CONFLICT");
        expectProblem(authed(post(c.path("/reservations/" + block + "/cancel")), c.owner), 404,
                "RESERVATION_NOT_FOUND");
        expectProblem(authed(post(c.path("/resources/" + room + "/blocks")).contentType(MediaType.APPLICATION_JSON)
                .content(blockJson(at(1, 9), at(1, 10), List.of())), c.member), 403, "FORBIDDEN");

        authed(delete(c.path("/resources/" + room + "/blocks/" + block)), c.owner).andExpect(status().isNoContent());
        reserve(c, other, room, at(1, 17), at(1, 18)).andExpect(status().isCreated());
    }

    // ── 공간 삭제 ──

    @Test
    void 공간을_지우면_시작_전_예약이_취소되고_담당자에게_알린다() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "AUTO", null);
        String booked = id(reserve(c, c.member, room, at(1, 10), at(1, 11)));

        authed(delete(c.path("/resources/" + room)), c.owner).andExpect(status().isNoContent());
        assertThat(stateOf(booked)).isEqualTo("CANCELED:RESOURCE_DELETED");
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RESERVATION_CANCELED'")).isEqualTo(1);
        expectProblem(authed(get(c.path("/resources/" + room + "/timetable?from=" + TODAY + "&to=" + TODAY)),
                c.member), 404, "RESOURCE_NOT_FOUND");
        // 지운 공간 이름은 다시 쓸 수 있다
        resource(c, "연습실", "AUTO", null);
    }

    // ── 배타 제약 (마지막 방어선) ──

    @Test
    void DB는_같은_공간의_확정끼리_겹침을_거부하고_대기끼리는_허용한다() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "AUTO", null);
        long resourceId = jdbc.queryForObject("SELECT id FROM resources WHERE public_id = ?::uuid", Long.class, room);
        long clubId = jdbc.queryForObject("SELECT club_id FROM resources WHERE id = ?", Long.class, resourceId);
        long owner = userId(c.owner);
        String insert = "INSERT INTO reservations (club_id, resource_id, kind, status, owner_user_id, "
                + "created_by_user_id, starts_at, ends_at) VALUES (?, ?, 'RESERVATION', ?, ?, ?, ?::timestamptz, "
                + "?::timestamptz)";

        jdbc.update(insert, clubId, resourceId, "PENDING", owner, owner, at(1, 10).toString(), at(1, 12).toString());
        jdbc.update(insert, clubId, resourceId, "PENDING", owner, owner, at(1, 11).toString(), at(1, 13).toString());
        jdbc.update(insert, clubId, resourceId, "CONFIRMED", owner, owner, at(1, 10).toString(),
                at(1, 11).toString());
        jdbc.update(insert, clubId, resourceId, "CONFIRMED", owner, owner, at(1, 11).toString(),
                at(1, 12).toString());
        assertThatThrownBy(() -> jdbc.update(insert, clubId, resourceId, "CONFIRMED", owner, owner,
                at(1, 10).plusSeconds(1800).toString(), at(1, 11).plusSeconds(1800).toString()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("reservations_no_overlap");
    }

    // ── 함께하는 사람 · 담당자 · 목록 (8-2) ──

    @Test
    void 함께하는_사람을_넣고_빠지며_담당자를_바꾼다() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "AUTO", null);
        TestTokens.Login p1 = c.join("멤버");
        TestTokens.Login p2 = c.join("멤버");

        String first = id(reserveWith(c, c.member, room, at(1, 19), at(1, 20),
                List.of(p1.userPublicId(), p2.userPublicId(), c.member.userPublicId()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.participants.length()").value(2)));
        expectProblem(reserveWith(c, c.member, room, at(1, 21), at(1, 22), List.of(login().userPublicId())), 404,
                "MEMBER_NOT_FOUND");
        authed(get(c.path("/resources/" + room + "/timetable?from=" + TODAY.plusDays(1) + "&to="
                + TODAY.plusDays(1))), p1)
                .andExpect(jsonPath("$.items[0].participants.length()").value(2));

        authed(delete(c.path("/reservations/" + first + "/participants/me")), p1).andExpect(status().isNoContent());
        expectProblem(authed(delete(c.path("/reservations/" + first + "/participants/me")), p1), 404,
                "RESERVATION_NOT_FOUND");

        expectProblem(authed(put(c.path("/reservations/" + first + "/owner")).contentType(MediaType.APPLICATION_JSON)
                .content(ownerJson(p2.userPublicId())), c.member), 403, "FORBIDDEN");
        expectProblem(authed(put(c.path("/reservations/" + first + "/owner")).contentType(MediaType.APPLICATION_JSON)
                .content(ownerJson(login().userPublicId())), c.owner), 404, "MEMBER_NOT_FOUND");
        authed(put(c.path("/reservations/" + first + "/owner")).contentType(MediaType.APPLICATION_JSON)
                .content(ownerJson(p2.userPublicId())), c.owner)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.owner.userId").value(p2.userPublicId().toString()))
                .andExpect(jsonPath("$.participants.length()").value(0));
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RESERVATION_ASSIGNED'")).isEqualTo(1);

        // 권한자가 취소하면 담당자와 함께하는 사람 모두에게
        String second = id(reserveWith(c, c.member, room, at(2, 19), at(2, 20), List.of(p1.userPublicId())));
        authed(post(c.path("/reservations/" + second + "/cancel")), c.owner).andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RESERVATION_CANCELED'")).isEqualTo(2);
    }

    @Test
    void 대기_목록은_권한자만_보고_다가오는_일정은_담당과_함께하는_예약을_보여준다() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "APPROVAL", null);
        reserve(c, c.member, room, at(1, 19), at(1, 20)).andExpect(status().isCreated());

        authed(get(c.path("/reservations?status=PENDING")), c.owner)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].status").value("PENDING"));
        expectProblem(authed(get(c.path("/reservations?status=PENDING")), c.member), 403, "FORBIDDEN");
        expectProblem(authed(get(c.path("/reservations?status=CONFIRMED")), c.owner), 400, "VALIDATION_FAILED");

        reserveWith(c, c.owner, room, at(2, 10), at(2, 11), List.of(c.member.userPublicId()))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
        // 멤버: 내 대기(1일 19시) + 함께하는 확정(2일 10시)
        authed(get("/me/reservations"), c.member)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].reservation.status").value("PENDING"))
                .andExpect(jsonPath("$.items[0].reservation.mine").value(true))
                .andExpect(jsonPath("$.items[1].reservation.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.items[1].resourceName").value("연습실"))
                .andExpect(jsonPath("$.items[1].club.clubId").value(c.id))
                .andExpect(jsonPath("$.items[1].reservation.mine").value(false));
        authed(get("/me/reservations"), c.owner)
                .andExpect(jsonPath("$.items[0].reservation.mine").value(true));

        // 시작이 지난 대기는 (일괄 처리 전이라도) 다가오는 일정에 없다
        clock.advance(java.time.Duration.ofDays(1).plusHours(20));
        authed(get("/me/reservations"), testTokens.again(c.member, ClientType.APP))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].reservation.status").value("CONFIRMED"));
    }

    @Test
    void 예약_한_건은_부원이_읽고_지운_공간도_이름이_나온다() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "APPROVAL", null);
        String reservation = id(reserveWith(c, c.owner, room, at(1, 19), at(1, 21), List.of(c.member.userPublicId())));

        authed(get(c.path("/reservations/" + reservation)), c.member)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resourceName").value("연습실"))
                .andExpect(jsonPath("$.reservation.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.reservation.participants[0].userId").value(c.member.userPublicId().toString()))
                .andExpect(jsonPath("$.reservation.mine").value(false));

        // 공간을 지우면 예약은 취소되지만 이름과 이유는 그대로 읽힌다
        authed(delete(c.path("/resources/" + room)), c.owner).andExpect(status().isNoContent());
        authed(get(c.path("/reservations/" + reservation)), c.member)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resourceName").value("연습실"))
                .andExpect(jsonPath("$.reservation.status").value("CANCELED"))
                .andExpect(jsonPath("$.reservation.endReason").value("RESOURCE_DELETED"));

        // 비부원은 403, 다른 동아리 주소 · 없는 ID는 404
        expectProblem(authed(get(c.path("/reservations/" + reservation)), login()), 403, "FORBIDDEN");
        Club other = club();
        expectProblem(authed(get(other.path("/reservations/" + reservation)), other.owner), 404,
                "RESERVATION_NOT_FOUND");
        expectProblem(authed(get(c.path("/reservations/" + UUID.randomUUID())), c.member), 404,
                "RESERVATION_NOT_FOUND");
    }

    @Test
    void 나가기와_강퇴는_시작_전_예약만_정리한다() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "AUTO", null);
        TestTokens.Login p1 = c.join("멤버");
        String mine = id(reserveWith(c, c.member, room, at(1, 19), at(1, 20), List.of(p1.userPublicId())));
        String his = id(reserveWith(c, p1, room, at(1, 21), at(1, 22), List.of(c.member.userPublicId())));
        String past = pastReservation(room, userId(c.member));

        authed(delete(c.path("/members/me")), c.member).andExpect(status().is2xxSuccessful());
        assertThat(stateOf(mine)).isEqualTo("CANCELED:MEMBER_LEFT");
        assertThat(stateOf(past)).isEqualTo("CONFIRMED:");
        assertThat(stateOf(his)).isEqualTo("CONFIRMED:");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation_participants WHERE user_id = ?", Long.class,
                userId(c.member))).isZero();
        // 함께하던 p1 + 예약 승인 권한자(소유자)
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RESERVATION_CANCELED'")).isEqualTo(2);

        authed(delete(c.path("/members/" + p1.userPublicId())), c.owner).andExpect(status().is2xxSuccessful());
        assertThat(stateOf(his)).isEqualTo("CANCELED:MEMBER_LEFT");
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RESERVATION_CANCELED'")).isEqualTo(2);
    }

    @Test
    void 동아리를_지우면_시작_전_예약과_공간이_정리된다() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "AUTO", null);
        String mine = id(reserve(c, c.owner, room, at(1, 10), at(1, 11)));
        String block = id(authed(post(c.path("/resources/" + room + "/blocks")).contentType(MediaType.APPLICATION_JSON)
                .content(blockJson(at(2, 10), at(2, 12), List.of())), c.owner));
        authed(delete(c.path("/members/me")), c.member).andExpect(status().is2xxSuccessful());

        authed(delete("/clubs/" + c.id), c.owner).andExpect(status().is2xxSuccessful());
        assertThat(stateOf(mine)).isEqualTo("CANCELED:CLUB_DELETED");
        assertThat(stateOf(block)).isEqualTo("CANCELED:CLUB_DELETED");
        assertThat(count("SELECT count(*) FROM resources WHERE deleted_at IS NULL")).isZero();
    }

    @Test
    void 시작이_지난_대기는_일괄_처리가_거절하고_알린다() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "APPROVAL", null);
        TestTokens.Login p1 = c.join("멤버");
        String soon = id(reserveWith(c, c.member, room, at(0, 10), at(0, 11), List.of(p1.userPublicId())));
        String later = id(reserve(c, c.member, room, at(1, 10), at(1, 11)));
        String old = pastReservation(room, userId(c.member));
        jdbc.update("UPDATE reservations SET status = 'PENDING', decided_at = NULL, decided_by_user_id = NULL "
                + "WHERE public_id = ?::uuid", old);
        long before = count("SELECT count(*) FROM notifications WHERE type = 'RESERVATION_REJECTED'");

        clock.advance(java.time.Duration.ofHours(2));
        assertThat(expiryJob.expireAll()).isEqualTo(2);
        assertThat(stateOf(soon)).isEqualTo("REJECTED:EXPIRED");
        assertThat(stateOf(old)).isEqualTo("REJECTED:EXPIRED");
        assertThat(stateOf(later)).isEqualTo("PENDING:");
        // 담당자 + 함께하는 사람, 오래된 것은 알림 없음
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RESERVATION_REJECTED'") - before)
                .isEqualTo(2);
        assertThat(expiryJob.expireAll()).isZero();
    }

    // ── 도우미 ──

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

    private String resource(Club c, String name, String mode, Integer maxHours) throws Exception {
        return JsonPath.read(authed(post(c.path("/resources")).contentType(MediaType.APPLICATION_JSON)
                .content(resourceJson(name, mode, maxHours)), c.owner)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.resourceId");
    }

    private static String resourceJson(String name, String mode, Integer maxHours) {
        return "{\"name\":\"" + name + "\",\"approvalMode\":\"" + mode + "\",\"bookingWindowDays\":14"
                + (maxHours == null ? "" : ",\"maxHours\":" + maxHours) + ",\"returnRecordEnabled\":false}";
    }

    /** 바로 예약되는 공간. {@code consent}는 noticeConsentRequired 값 */
    private String noticeRoom(Club c, String notice, String consent) throws Exception {
        return JsonPath.read(authed(post(c.path("/resources")).contentType(MediaType.APPLICATION_JSON)
                .content(roomJson("\"notice\":\"" + notice + "\",\"noticeConsentRequired\":" + consent)), c.owner)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.resourceId");
    }

    private ResultActions putRoom(Club c, String room, String extra) throws Exception {
        return authed(put(c.path("/resources/" + room)).contentType(MediaType.APPLICATION_JSON)
                .content(roomJson(extra)), c.owner);
    }

    private static String roomJson(String extra) {
        return "{\"name\":\"연습실\",\"approvalMode\":\"AUTO\",\"bookingWindowDays\":14,\"returnRecordEnabled\":false,"
                + extra + "}";
    }

    private String noticeHash(Club c) throws Exception {
        return JsonPath.read(authed(get(c.path("/resources")), c.member).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.items[0].noticeHash");
    }

    private ResultActions reserveExtra(Club c, TestTokens.Login login, String resource, Instant startsAt,
            Instant endsAt, String extra) throws Exception {
        return authed(post(c.path("/reservations")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"resourceId\":\"" + resource + "\",\"startsAt\":\"" + startsAt + "\",\"endsAt\":\""
                        + endsAt + "\"," + extra + "}"), login);
    }

    private ResultActions reserve(Club c, TestTokens.Login login, String resource, Instant startsAt, Instant endsAt)
            throws Exception {
        return reserve(c, login, resource, startsAt, endsAt, null);
    }

    private ResultActions reserve(Club c, TestTokens.Login login, String resource, Instant startsAt, Instant endsAt,
            UUID ownerId) throws Exception {
        return authed(post(c.path("/reservations")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"resourceId\":\"" + resource + "\",\"startsAt\":\"" + startsAt + "\",\"endsAt\":\""
                        + endsAt + "\"" + (ownerId == null ? "" : ",\"ownerId\":\"" + ownerId + "\"") + "}"), login);
    }

    private ResultActions reserveWith(Club c, TestTokens.Login login, String resource, Instant startsAt,
            Instant endsAt, List<UUID> participants) throws Exception {
        return authed(post(c.path("/reservations")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"resourceId\":\"" + resource + "\",\"startsAt\":\"" + startsAt + "\",\"endsAt\":\""
                        + endsAt + "\",\"participantIds\":["
                        + String.join(",", participants.stream().map(u -> "\"" + u + "\"").toList()) + "]}"), login);
    }

    private static String ownerJson(UUID userId) {
        return "{\"userId\":\"" + userId + "\"}";
    }

    /** 열흘 전 10~11시 확정 예약을 바로 넣는다 (API는 지난 시각을 받지 않음) */
    private String pastReservation(String resource, long ownerId) {
        return jdbc.queryForObject("""
                INSERT INTO reservations (club_id, resource_id, kind, status, owner_user_id, created_by_user_id,
                                          starts_at, ends_at, decided_by_user_id, decided_at)
                SELECT club_id, id, 'RESERVATION', 'CONFIRMED', ?, ?, ?, ?, ?, now() FROM resources
                WHERE public_id = ?::uuid
                RETURNING public_id::text
                """, String.class, ownerId, ownerId, java.sql.Timestamp.from(at(-10, 10)),
                java.sql.Timestamp.from(at(-10, 11)), ownerId, resource);
    }

    private static String blockJson(Instant startsAt, Instant endsAt, List<String> cancel) {
        return "{\"startsAt\":\"" + startsAt + "\",\"endsAt\":\"" + endsAt + "\",\"cancelReservationIds\":["
                + String.join(",", cancel.stream().map(s -> "\"" + s + "\"").toList()) + "]}";
    }

    /** 시계 기준 날짜에서 {@code days}일 뒤 서울 {@code hour}시 */
    static Instant at(int days, int hour) {
        return SceneTime.startOf(TODAY.plusDays(days)).plusSeconds(hour * 3600L);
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
