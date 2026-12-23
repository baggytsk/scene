package scene.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.photo.InMemoryPhotoStorage;
import scene.photo.TestImages;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 사용 후 기록: 끝난 뒤 24시간 · 담당자만 남기기 · 본인과 승인 권한자만 보기 · 확인 · 90일 정리 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class,
        InMemoryPhotoStorage.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class ReservationReturnApiTest {

    /** 한 시간짜리 예약이 막 끝난 시각 */
    static final Instant ENDS = MutableClock.BASE;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TestTokens testTokens;

    @Autowired
    MutableClock clock;

    @Autowired
    InMemoryPhotoStorage storage;

    @Autowired
    ReturnCleanupJob cleanup;

    @Autowired
    ReservationReminderJob reminders;

    @Autowired
    TransactionTemplate tx;

    TestTokens.Login owner;
    TestTokens.Login member;
    TestTokens.Login friend;
    String club;
    String room;
    String reservation;

    @BeforeEach
    void setUp() throws Exception {
        owner = login();
        member = login();
        friend = login();
        club = club(owner);
        join(club, member);
        join(club, friend);
        room = JsonPath.read(send(post("/clubs/" + club + "/resources").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name":"연습실","approvalMode":"AUTO","bookingWindowDays":14,"returnRecordEnabled":true}"""),
                owner).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.resourceId");
        reservation = reservation(ENDS);
        jdbc.update("""
                INSERT INTO reservation_participants (club_id, reservation_id, user_id)
                SELECT r.club_id, r.id, u.id FROM reservations r, users u
                WHERE r.public_id = ?::uuid AND u.public_id = ?""", reservation, friend.userPublicId());
    }

    @AfterEach
    void cleanUp() {
        storage.reset();
    }

    @Test
    void 담당자가_남기면_본인과_승인_권한자만_본다() throws Exception {
        String a = photo(club, member);
        String b = photo(club, member);
        write(member, "거울 옆 콘센트가 고장났어요", List.of(b, a)).andExpect(status().isOk())
                .andExpect(jsonPath("$.photos[0].photoId").value(b))
                .andExpect(jsonPath("$.photos[0].url").value(endsWith("/internal/photos/" + b + "/display.jpg")))
                .andExpect(jsonPath("$.confirmedAt").doesNotExist());

        detail(member).andExpect(jsonPath("$.returnRecord.photos.length()").value(2))
                .andExpect(jsonPath("$.returnWritable").value(true));
        detail(owner).andExpect(jsonPath("$.returnRecord.message").value("거울 옆 콘센트가 고장났어요"))
                .andExpect(jsonPath("$.returnWritable").value(false));
        // 함께 쓴 부원도 다른 부원처럼 기록 · 사진 주소를 못 받는다
        TestTokens.Login other = login();
        join(club, other);
        for (TestTokens.Login viewer : List.of(friend, other)) {
            detail(viewer).andExpect(status().isOk()).andExpect(jsonPath("$.returnRecord").doesNotExist())
                    .andExpect(jsonPath("$.returnWritable").value(false))
                    .andExpect(content().string(not(containsString(a))));
            expect(send(get(returns()), viewer), 403, "FORBIDDEN");
            expect(write(viewer, "나도", List.of()), 403, "FORBIDDEN");
            expect(confirm(viewer), 403, "FORBIDDEN");
        }
        // 승인 권한자도 남의 예약에는 못 남긴다. 부원이 아니면 모두 막힌다
        expect(write(owner, "대신", List.of()), 403, "FORBIDDEN");
        TestTokens.Login stranger = login();
        expect(detail(stranger), 403, "FORBIDDEN");
        expect(write(stranger, "나도", List.of()), 403, "FORBIDDEN");
        // 다른 동아리의 승인 권한자가 자기 동아리 경로로 불러도 못 찾는다
        String other2 = club(stranger);
        expect(send(post("/clubs/" + other2 + "/reservations/" + reservation + "/return/confirm"), stranger), 404,
                "RESERVATION_NOT_FOUND");
    }

    @Test
    void 끝난_시각부터_24시간_전까지만_남긴다() throws Exception {
        jdbc.update("UPDATE reservations SET ends_at = ? WHERE public_id = ?::uuid",
                Timestamp.from(ENDS.plusSeconds(1)), reservation);
        expect(write(member, "아직", List.of()), 409, "RETURN_CLOSED");
        detail(member).andExpect(jsonPath("$.returnWritable").value(false));
        toWrite(member, 0);

        advance(Duration.ofSeconds(1));
        detail(member).andExpect(jsonPath("$.returnWritable").value(true));
        toWrite(member, 1);
        toWrite(friend, 0);
        advance(Duration.ofHours(24).minusSeconds(1));
        toWrite(member, 1);
        write(member, "마지막 순간", List.of()).andExpect(status().isOk());
        toWrite(member, 0);

        advance(Duration.ofSeconds(1));
        expect(write(member, "늦음", List.of()), 409, "RETURN_CLOSED");
        detail(member).andExpect(jsonPath("$.returnWritable").value(false))
                .andExpect(jsonPath("$.returnRecord.message").value("마지막 순간"));
    }

    @Test
    void 고치면_빠진_사진만_지우고_확인한_뒤에는_못_고친다() throws Exception {
        String a = photo(club, member);
        String b = photo(club, member);
        write(member, "처음", List.of(a)).andExpect(status().isOk());
        write(member, null, List.of(b)).andExpect(status().isOk()).andExpect(jsonPath("$.message").doesNotExist());
        assertThat(List.of(state(a), state(b))).containsExactly("DELETED", "IN_USE");
        write(member, null, List.of(b)).andExpect(status().isOk());

        String first = JsonPath.read(confirm(owner).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(), "$.confirmedAt");
        advance(Duration.ofMinutes(5));
        confirm(owner).andExpect(status().isOk()).andExpect(jsonPath("$.confirmedAt").value(first));
        expect(write(member, "몰래", List.of()), 409, "RETURN_CONFIRMED");
        assertThat(state(b)).isEqualTo("IN_USE");
        detail(member).andExpect(jsonPath("$.returnWritable").value(false))
                .andExpect(jsonPath("$.returnRecord.confirmedAt").value(first));
    }

    @Test
    void 쓸_수_없는_입력과_상태() throws Exception {
        expect(write(member, null, List.of()), 400, "VALIDATION_FAILED");
        expect(write(member, "   ", List.of()), 400, "VALIDATION_FAILED");
        expect(write(member, "가".repeat(501), List.of()), 400, "VALIDATION_FAILED");
        String mine = photo(club, member);
        expect(write(member, null, List.of(mine, mine)), 400, "VALIDATION_FAILED");
        List<String> eleven = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            eleven.add(UUID.randomUUID().toString());
        }
        expect(write(member, null, eleven), 400, "VALIDATION_FAILED");
        // 남의 사진 · 다른 동아리 사진 · 게시판용 사진. 실패하면 기록도 남지 않는다
        String elsewhere = club(member);
        for (String bad : List.of(photo(club, friend), photo(elsewhere, member), photo(club, member, "CLUB_POST"))) {
            expect(write(member, "사진", List.of(bad)), 400, "PHOTO_NOT_USABLE");
        }
        assertThat(count("reservation_returns")).isZero();
        expect(confirm(owner), 404, "RETURN_NOT_FOUND");

        jdbc.update("UPDATE resources SET return_record_enabled = false");
        expect(write(member, "꺼진 공간", List.of()), 409, "RESERVATION_STATE_CHANGED");
        detail(member).andExpect(jsonPath("$.returnWritable").value(false));
        toWrite(member, 0);
        jdbc.update("UPDATE resources SET return_record_enabled = true");
        jdbc.update("UPDATE reservations SET status = 'CANCELED', end_reason = 'CANCELED_BY_OWNER'");
        expect(write(member, "취소된 예약", List.of()), 409, "RESERVATION_STATE_CHANGED");
    }

    @Test
    void 기록이_없어도_다시_예약할_수_있고_목록에는_기록_없음으로_보인다() throws Exception {
        send(post("/clubs/" + club + "/reservations").contentType(MediaType.APPLICATION_JSON).content(
                "{\"resourceId\":\"" + room + "\",\"startsAt\":\"" + ENDS.plus(Duration.ofHours(1)) + "\",\"endsAt\":\""
                        + ENDS.plus(Duration.ofHours(2)) + "\"}"), member).andExpect(status().isCreated());
        String written = reservation(ENDS.minus(Duration.ofHours(2)));
        String old = reservation(ENDS.minus(Duration.ofDays(8)));
        String oldMissing = reservation(ENDS.minus(Duration.ofDays(9)));
        for (String id : List.of(written, old)) {
            jdbc.update("""
                    INSERT INTO reservation_returns (club_id, reservation_id, message)
                    SELECT club_id, id, '기록' FROM reservations WHERE public_id = ?::uuid""", id);
        }

        send(get(returns()), owner).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].reservation.reservationId").value(reservation))
                .andExpect(jsonPath("$.items[0].state").value("MISSING"))
                .andExpect(jsonPath("$.items[0].resourceName").value("연습실"))
                .andExpect(jsonPath("$.items[1].reservation.reservationId").value(written))
                .andExpect(jsonPath("$.items[1].state").value("WRITTEN"))
                // 7일이 지나도 확인 전이면 남는다
                .andExpect(jsonPath("$.items[2].reservation.reservationId").value(old))
                .andExpect(content().string(not(containsString(oldMissing))));

        send(post("/clubs/" + club + "/reservations/" + old + "/return/confirm"), owner).andExpect(status().isOk());
        send(get(returns()), owner).andExpect(jsonPath("$.items.length()").value(2));
    }

    @Test
    void 구십일이_되면_안_보이고_일괄_처리가_메시지와_사진을_지운다() throws Exception {
        String a = photo(club, member);
        write(member, "기록", List.of(a)).andExpect(status().isOk());

        advance(Duration.ofDays(90).minusSeconds(1));
        assertThat(cleanup.cleanAll()).isZero();
        detail(member).andExpect(jsonPath("$.returnRecord.message").value("기록"));

        advance(Duration.ofSeconds(1));
        detail(member).andExpect(status().isOk()).andExpect(jsonPath("$.returnRecord").doesNotExist());
        assertThat(cleanup.cleanAll()).isEqualTo(1);
        assertThat(cleanup.cleanAll()).isZero();
        assertThat(count("reservation_returns") + count("reservation_return_photos")).isZero();
        assertThat(state(a)).isEqualTo("DELETED");
        assertThat(count("reservations")).isEqualTo(1);
    }

    @Test
    void 켜_둔_공간만_종료_알림이_기록을_안내한다() throws Exception {
        jdbc.update("UPDATE reservations SET starts_at = starts_at + interval '5 minutes', "
                + "ends_at = ends_at + interval '5 minutes', created_at = starts_at - interval '1 day'");
        tx.execute(s -> reminders.remind());

        String ending = "연습실 예약이 10분 뒤 끝나요";
        send(get("/me/notifications"), member).andExpect(jsonPath("$.items[0].body")
                .value(ending + ". 끝나면 담당자가 사용 후 기록을 남길 수 있어요"));
        jdbc.update("UPDATE resources SET return_record_enabled = false");
        send(get("/me/notifications"), member).andExpect(jsonPath("$.items[0].body").value(ending));
    }

    // ── 도우미 ──

    /** Access 토큰(30분)이 만료되지 않게 새로 받는다 */
    private void advance(Duration duration) {
        clock.advance(duration);
        owner = testTokens.again(owner, ClientType.APP);
        member = testTokens.again(member, ClientType.APP);
        friend = testTokens.again(friend, ClientType.APP);
    }

    /** member가 담당자인 한 시간짜리 확정 예약 */
    private String reservation(Instant endsAt) {
        return jdbc.queryForObject("""
                INSERT INTO reservations (club_id, resource_id, kind, status, owner_user_id, created_by_user_id,
                                          starts_at, ends_at)
                SELECT s.club_id, s.id, 'RESERVATION', 'CONFIRMED', u.id, u.id, ?, ? FROM resources s, users u
                WHERE s.public_id = ?::uuid AND u.public_id = ? RETURNING public_id::text""", String.class,
                Timestamp.from(endsAt.minus(Duration.ofHours(1))), Timestamp.from(endsAt), room,
                member.userPublicId());
    }

    private ResultActions write(TestTokens.Login login, String message, List<String> photos) throws Exception {
        return send(put("/clubs/" + club + "/reservations/" + reservation + "/return")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{" + (message == null ? "" : "\"message\":\"" + message + "\",") + "\"photoIds\":"
                        + photos.stream().map(p -> "\"" + p + "\"").collect(Collectors.joining(",", "[", "]")) + "}"),
                login);
    }

    private ResultActions confirm(TestTokens.Login login) throws Exception {
        return send(post("/clubs/" + club + "/reservations/" + reservation + "/return/confirm"), login);
    }

    private ResultActions detail(TestTokens.Login login) throws Exception {
        return send(get("/clubs/" + club + "/reservations/" + reservation), login);
    }

    private void toWrite(TestTokens.Login login, int count) throws Exception {
        send(get("/me/reservations"), login).andExpect(jsonPath("$.returnsToWrite.length()").value(count));
    }

    private String returns() {
        return "/clubs/" + club + "/reservation-returns";
    }

    private String photo(String clubId, TestTokens.Login login) throws Exception {
        return photo(clubId, login, "CLUB_ITEM");
    }

    private String photo(String clubId, TestTokens.Login login, String purpose) throws Exception {
        return JsonPath.read(send(multipart("/photos").file(new MockMultipartFile("file", "a.jpg", "image/jpeg",
                TestImages.jpeg(40, 20))).param("purpose", purpose).param("clubId", clubId), login)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.photoId");
    }

    private String club(TestTokens.Login by) throws Exception {
        String name = "크루" + UUID.randomUUID().toString().substring(0, 6);
        return send(post("/clubs").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"CREW\",\"name\":\"" + name + "\",\"region\":\"SEOUL\"}"), by)
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader(HttpHeaders.LOCATION)
                .substring("/clubs/".length());
    }

    private void join(String clubId, TestTokens.Login login) {
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                SELECT c.id, u.id, 'ACTIVE', r.id, now()
                FROM clubs c JOIN club_roles r ON r.club_id = c.id AND r.name = '멤버', users u
                WHERE c.public_id = ?::uuid AND u.public_id = ?""", clubId, login.userPublicId());
    }

    private String state(String photo) {
        return jdbc.queryForObject("SELECT status FROM photos WHERE public_id = ?::uuid", String.class, photo);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private TestTokens.Login login() {
        return testTokens.login(UserStatus.ACTIVE, ClientType.APP);
    }

    private ResultActions send(AbstractMockHttpServletRequestBuilder<?> request, TestTokens.Login login)
            throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken()));
    }

    private static void expect(ResultActions result, int status, String code) throws Exception {
        result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
    }
}
