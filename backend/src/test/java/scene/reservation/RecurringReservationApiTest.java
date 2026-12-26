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
import java.time.Duration;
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

/** 정기 예약 (FN-13). 시계는 2026-12-01(화) 09:00(서울) 고정 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class RecurringReservationApiTest {

    static final LocalDate TODAY = SceneTime.date(MutableClock.BASE);

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TestTokens testTokens;

    @Autowired
    MutableClock clock;

    @Test
    void 기간_안_요일_회차가_모두_확정으로_생기고_권한자만_만든다() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "APPROVAL", 1);

        String created = recur(c, c.owner, room, 2, 19, 21, TODAY, TODAY.plusDays(56), null, List.of())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.weekday").value(2))
                .andExpect(jsonPath("$.owner.userId").value(c.owner.userPublicId().toString()))
                .andExpect(jsonPath("$.skippedDates.length()").value(0))
                .andReturn().getResponse().getContentAsString();
        String rule = JsonPath.read(created, "$.recurrenceId");
        assertThat(jdbc.queryForList("SELECT starts_at FROM reservations WHERE recurrence_id IS NOT NULL "
                + "AND status = 'CONFIRMED' ORDER BY starts_at", Instant.class))
                .hasSize(9).first().isEqualTo(at(0, 19));
        authed(get(c.path("/resources/" + room + "/timetable?from=" + TODAY.plusDays(7) + "&to="
                + TODAY.plusDays(7))), c.member)
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].recurrenceId").value(rule))
                .andExpect(jsonPath("$.items[0].memo").value("정기 연습"))
                .andExpect(jsonPath("$.items[0].endsAt").value(at(7, 21).toString()));
        authed(get(c.path("/recurring-reservations")), c.owner)
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].resourceName").value("연습실"));

        // 시작이 지난 오늘 칸은 빠진다 · 24시는 다음 날 0시 · 반열린 구간
        clock.advance(Duration.ofHours(14));
        c.refresh();
        recur(c, c.owner, room, 2, 22, 24, TODAY, TODAY.plusDays(7), null, List.of())
                .andExpect(status().isCreated());
        assertThat(count("SELECT count(*) FROM reservations WHERE starts_at = '" + at(0, 22) + "'")).isZero();
        assertThat(count("SELECT count(*) FROM reservations WHERE ends_at = '" + at(8, 0) + "'")).isEqualTo(1);
        reserve(c, c.owner, room, at(8, 0), at(8, 1)).andExpect(status().isCreated());

        expectProblem(recur(c, c.member, room, 3, 19, 21, TODAY.plusDays(1), TODAY.plusDays(8), null, List.of()),
                403, "FORBIDDEN");
        expectProblem(authed(get(c.path("/recurring-reservations")), c.member), 403, "FORBIDDEN");
        expectProblem(recur(c, c.owner, room, 3, 19, 21, TODAY.plusDays(1), TODAY.plusDays(1).plusMonths(6)
                .plusDays(1), null, List.of()), 400, "VALIDATION_FAILED");
        expectProblem(recur(c, c.owner, room, 3, 19, 21, TODAY.minusDays(1), TODAY.plusDays(8), null, List.of()),
                400, "VALIDATION_FAILED");
        expectProblem(recur(c, c.owner, room, 3, 21, 19, TODAY, TODAY.plusDays(8), null, List.of()),
                400, "VALIDATION_FAILED");
        // 기간 안에 그 요일이 없다
        expectProblem(recur(c, c.owner, room, 5, 19, 21, TODAY.plusDays(1), TODAY.plusDays(2), null, List.of()),
                400, "VALIDATION_FAILED");
        expectProblem(recur(c, c.owner, room, 3, 19, 21, TODAY, TODAY.plusDays(8),
                login().userPublicId(), List.of()), 404, "MEMBER_NOT_FOUND");
    }

    @Test
    void 확정과_겹치는_회차는_확인받고_건너뛰며_겹치는_대기는_거절된다() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "APPROVAL", null);
        jdbc.update("UPDATE resources SET booking_window_days = 15");
        reserve(c, c.owner, room, at(7, 19), at(7, 20)).andExpect(status().isCreated());
        String pending = id(reserve(c, c.member, room, at(14, 20), at(14, 21)).andExpect(status().isCreated()));

        expectProblem(recur(c, c.owner, room, 2, 19, 21, TODAY, TODAY.plusDays(28), null, List.of()), 409,
                "RECURRENCE_OVERLAPS")
                .andExpect(jsonPath("$.occurrences.length()").value(1))
                .andExpect(jsonPath("$.occurrences[0].date").value(TODAY.plusDays(7).toString()))
                .andExpect(jsonPath("$.occurrences[0].reservations[0].startsAt").value(at(7, 19).toString()));
        assertThat(count("SELECT count(*) FROM recurring_reservations")).isZero();

        // 그사이 새 확정이 생기면 다시 409
        reserve(c, c.owner, room, at(21, 20), at(21, 22)).andExpect(status().isCreated());
        expectProblem(recur(c, c.owner, room, 2, 19, 21, TODAY, TODAY.plusDays(28), null,
                List.of(TODAY.plusDays(7))), 409, "RECURRENCE_OVERLAPS")
                .andExpect(jsonPath("$.occurrences.length()").value(2));

        recur(c, c.owner, room, 2, 19, 21, TODAY, TODAY.plusDays(28), null,
                List.of(TODAY.plusDays(7), TODAY.plusDays(21)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.skippedDates.length()").value(2));
        assertThat(count("SELECT count(*) FROM reservations WHERE recurrence_id IS NOT NULL")).isEqualTo(3);
        assertThat(stateOf(pending)).isEqualTo("REJECTED:OVERLAPPED");
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RESERVATION_REJECTED'")).isEqualTo(1);
        expectProblem(reserve(c, c.member, room, at(14, 19), at(14, 20)), 409, "RESERVATION_CONFLICT");
    }

    @Test
    void 한_회차만_취소하고_이름_담당자를_바꿔도_그날은_빈_칸이고_회차는_그대로다() throws Exception {
        Club c = club();
        TestTokens.Login manager = c.join("운영진");
        String room = resource(c, "연습실", "AUTO", null);
        String rule = ruleId(recur(c, c.owner, room, 2, 19, 21, TODAY, TODAY.plusDays(28), null, List.of()));
        List<String> ids = occurrences(rule);
        assertThat(ids).hasSize(5);

        authed(post(c.path("/reservations/" + ids.get(1) + "/cancel")), c.owner).andExpect(status().isOk());
        // 회차 하나만 담당자를 바꿔 둔다
        authed(put(c.path("/reservations/" + ids.get(2) + "/owner")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"userId\":\"" + c.member.userPublicId() + "\"}"), c.owner).andExpect(status().isOk());

        // 그대로 보내면 아무것도 안 바뀐다
        update(c, c.owner, rule, "정기 연습", 2, 19, 21, TODAY.plusDays(28), c.owner.userPublicId(), List.of())
                .andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM notifications WHERE type LIKE 'RECURRING%'")).isZero();

        update(c, c.owner, rule, "화요 정기", 2, 19, 21, TODAY.plusDays(28), manager.userPublicId(), List.of())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("화요 정기"))
                .andExpect(jsonPath("$.owner.userId").value(manager.userPublicId().toString()));
        assertThat(occurrences(rule)).isEqualTo(ids);
        assertThat(stateOf(ids.get(1))).isEqualTo("CANCELED:CANCELED_BY_OWNER");
        assertThat(count("SELECT count(*) FROM reservations WHERE recurrence_id IS NOT NULL")).isEqualTo(5);
        assertThat(jdbc.queryForList("SELECT u.public_id FROM reservations r JOIN users u ON u.id = r.owner_user_id "
                + "WHERE r.status = 'CONFIRMED' ORDER BY r.starts_at", UUID.class))
                .containsExactly(manager.userPublicId(), c.member.userPublicId(), manager.userPublicId(),
                        manager.userPublicId());
        assertThat(count("SELECT count(*) FROM reservations WHERE memo = '화요 정기' AND status = 'CONFIRMED'"))
                .isEqualTo(4);
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RECURRING_RESERVATION_ASSIGNED'"))
                .isEqualTo(1);
        expectProblem(update(c, c.member, rule, "x", 2, 19, 21, TODAY.plusDays(28), manager.userPublicId(),
                List.of()), 403, "FORBIDDEN");
        expectProblem(update(c, c.owner, UUID.randomUUID().toString(), "x", 2, 19, 21, TODAY.plusDays(28),
                manager.userPublicId(), List.of()), 404, "RECURRENCE_NOT_FOUND");
    }

    @Test
    void 시각을_바꾸면_시작_전_회차만_새_시각이고_진행_중인_오늘_회차는_그대로다() throws Exception {
        Club c = club();
        String room = resource(c, "연습실", "AUTO", null);
        String rule = ruleId(recur(c, c.owner, room, 2, 19, 21, TODAY, TODAY.plusDays(21), null, List.of()));
        clock.advance(Duration.ofMinutes(10 * 60 + 30)); // 19:30, 오늘 회차 진행 중
        c.refresh();

        // 자기 회차(19~21)와 겹치는 20~22로 바꿔도 된다
        update(c, c.owner, rule, "정기 연습", 2, 20, 22, TODAY.plusDays(21), c.owner.userPublicId(), List.of())
                .andExpect(status().isOk());
        assertThat(jdbc.queryForList("SELECT starts_at FROM reservations WHERE status = 'CONFIRMED' "
                + "ORDER BY starts_at", Instant.class))
                .containsExactly(at(0, 19), at(7, 20), at(14, 20), at(21, 20));
        assertThat(count("SELECT count(*) FROM reservations WHERE end_reason = 'RECURRENCE_CHANGED'")).isEqualTo(3);

        // 끝일 줄이기 · 늘리기 (요일 · 시각 그대로)
        update(c, c.owner, rule, "정기 연습", 2, 20, 22, TODAY.plusDays(7), c.owner.userPublicId(), List.of())
                .andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM reservations WHERE status = 'CONFIRMED'")).isEqualTo(2);
        update(c, c.owner, rule, "정기 연습", 2, 20, 22, TODAY.plusDays(28), c.owner.userPublicId(), List.of())
                .andExpect(status().isOk());
        assertThat(jdbc.queryForList("SELECT starts_at FROM reservations WHERE status = 'CONFIRMED' "
                + "ORDER BY starts_at", Instant.class))
                .containsExactly(at(0, 19), at(7, 20), at(14, 20), at(21, 20), at(28, 20));
        expectProblem(update(c, c.owner, rule, "정기 연습", 2, 20, 22, TODAY.plusMonths(7),
                c.owner.userPublicId(), List.of()), 400, "VALIDATION_FAILED");

        // 시작일 전 규칙을 바꿔도 시작일 앞에는 회차가 없다
        String later = ruleId(recur(c, c.owner, room, 4, 10, 12, TODAY.plusDays(14), TODAY.plusDays(28), null,
                List.of()));
        update(c, c.owner, later, "정기 연습", 3, 10, 12, TODAY.plusDays(28), c.owner.userPublicId(), List.of())
                .andExpect(status().isOk());
        assertThat(jdbc.queryForList("SELECT starts_at FROM reservations WHERE status = 'CONFIRMED' "
                + "AND starts_at >= ? AND extract(hour FROM starts_at AT TIME ZONE 'Asia/Seoul') = 10 "
                + "ORDER BY starts_at", Instant.class, java.sql.Timestamp.from(at(0, 0))))
                .containsExactly(at(15, 10), at(22, 10));
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RECURRING_RESERVATION_CHANGED'")).isZero();
    }

    @Test
    void 남은_회차를_취소하거나_공간을_지우면_정기_예약이_끝난다() throws Exception {
        Club c = club();
        TestTokens.Login manager = c.join("운영진");
        String room = resource(c, "연습실", "AUTO", null);
        String rule = ruleId(recur(c, c.owner, room, 3, 19, 21, TODAY, TODAY.plusDays(21), manager.userPublicId(),
                List.of()));
        authed(delete(c.path("/recurring-reservations/" + rule)), c.owner).andExpect(status().isNoContent());
        assertThat(count("SELECT count(*) FROM reservations WHERE end_reason = 'CANCELED_BY_APPROVER'"))
                .isEqualTo(3);
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RECURRING_RESERVATION_CANCELED'"))
                .isEqualTo(1);
        expectProblem(authed(delete(c.path("/recurring-reservations/" + rule)), c.owner), 409,
                "RESERVATION_STATE_CHANGED");
        authed(get(c.path("/recurring-reservations")), c.owner).andExpect(jsonPath("$.items.length()").value(0));

        String second = ruleId(recur(c, c.owner, room, 3, 19, 21, TODAY, TODAY.plusDays(21), null, List.of()));
        authed(delete(c.path("/resources/" + room)), c.owner).andExpect(status().isNoContent());
        assertThat(count("SELECT count(*) FROM recurring_reservations WHERE canceled_at IS NULL")).isZero();
        assertThat(count("SELECT count(*) FROM reservations WHERE end_reason = 'RESOURCE_DELETED'")).isEqualTo(3);
        expectProblem(update(c, c.owner, second, "x", 3, 19, 21, TODAY.plusDays(21), c.owner.userPublicId(),
                List.of()), 404, "RESOURCE_NOT_FOUND");
    }

    @Test
    void 담당자가_나가면_정기_예약과_남은_회차는_소유자에게_넘어가고_권한자에게_알린다() throws Exception {
        Club c = club();
        TestTokens.Login manager = c.join("운영진");
        String room = resource(c, "연습실", "AUTO", null);
        String rule = ruleId(recur(c, c.owner, room, 2, 19, 21, TODAY, TODAY.plusDays(14), c.member.userPublicId(),
                List.of()));
        String single = id(reserve(c, c.member, room, at(1, 10), at(1, 11)).andExpect(status().isCreated()));
        assertThat(count("SELECT count(*) FROM notifications WHERE type = 'RECURRING_RESERVATION_ASSIGNED'"))
                .isEqualTo(1);
        clock.advance(Duration.ofHours(11)); // 20:00, 오늘 회차 진행 중
        c.refresh();

        authed(delete(c.path("/members/me")), c.member).andExpect(status().is2xxSuccessful());

        assertThat(jdbc.queryForObject("SELECT u.public_id FROM recurring_reservations rr "
                + "JOIN users u ON u.id = rr.owner_user_id", UUID.class)).isEqualTo(c.owner.userPublicId());
        assertThat(jdbc.queryForList("SELECT u.public_id FROM reservations r JOIN users u ON u.id = r.owner_user_id "
                + "WHERE r.recurrence_id IS NOT NULL AND r.status = 'CONFIRMED' ORDER BY r.starts_at", UUID.class))
                .containsExactly(c.member.userPublicId(), c.owner.userPublicId(), c.owner.userPublicId());
        assertThat(stateOf(single)).isEqualTo("CANCELED:MEMBER_LEFT");
        assertThat(jdbc.queryForList("SELECT u.public_id FROM notifications n JOIN users u ON u.id = n.user_id "
                + "WHERE n.type = 'RECURRING_RESERVATION_OWNER_CHANGED'", UUID.class))
                .containsExactlyInAnyOrder(c.owner.userPublicId(), manager.userPublicId());
        authed(get(c.path("/recurring-reservations")), c.owner)
                .andExpect(jsonPath("$.items[0].recurrenceId").value(rule))
                .andExpect(jsonPath("$.items[0].owner.userId").value(c.owner.userPublicId().toString()));
    }

    // ── 도우미 ──

    private ResultActions recur(Club c, TestTokens.Login login, String resource, int weekday, int startHour,
            int endHour, LocalDate startsOn, LocalDate endsOn, UUID ownerId, List<LocalDate> skip) throws Exception {
        return authed(post(c.path("/recurring-reservations")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"resourceId\":\"" + resource + "\",\"name\":\"정기 연습\",\"weekday\":" + weekday
                        + ",\"startHour\":" + startHour + ",\"endHour\":" + endHour + ",\"startsOn\":\"" + startsOn
                        + "\",\"endsOn\":\"" + endsOn + "\"" + (ownerId == null ? "" : ",\"ownerId\":\"" + ownerId + "\"")
                        + ",\"skipDates\":" + dates(skip) + "}"), login);
    }

    private ResultActions update(Club c, TestTokens.Login login, String rule, String name, int weekday,
            int startHour, int endHour, LocalDate endsOn, UUID ownerId, List<LocalDate> skip) throws Exception {
        return authed(put(c.path("/recurring-reservations/" + rule)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"weekday\":" + weekday + ",\"startHour\":" + startHour
                        + ",\"endHour\":" + endHour + ",\"endsOn\":\"" + endsOn + "\",\"ownerId\":\"" + ownerId
                        + "\",\"skipDates\":" + dates(skip) + "}"), login);
    }

    private static String dates(List<LocalDate> dates) {
        return "[" + String.join(",", dates.stream().map(d -> "\"" + d + "\"").toList()) + "]";
    }

    private static String ruleId(ResultActions result) throws Exception {
        return JsonPath.read(result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),
                "$.recurrenceId");
    }

    /** 그 정기 예약의 회차 공개 ID, 시작 순 */
    private List<String> occurrences(String rule) {
        return jdbc.queryForList("SELECT r.public_id::text FROM reservations r JOIN recurring_reservations rr "
                + "ON rr.id = r.recurrence_id WHERE rr.public_id = ?::uuid ORDER BY r.starts_at", String.class, rule);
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
        TestTokens.Login owner;
        TestTokens.Login member;

        /** 시계를 Access 수명보다 넘긴 뒤 새 토큰 */
        void refresh() {
            owner = testTokens.again(owner, ClientType.APP);
            member = testTokens.again(member, ClientType.APP);
        }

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
