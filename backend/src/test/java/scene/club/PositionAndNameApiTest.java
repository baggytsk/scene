package scene.club;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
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
import scene.notification.Fixtures;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;
import scene.user.WithdrawalCompleted;

/** 내 포지션 · 기수 · 정기 연습 · 소모임 · 동아리 이름 (FN-2) */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class PositionAndNameApiTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    TestTokens testTokens;
    @Autowired
    MutableClock clock;
    @Autowired
    ApplicationEventPublisher events;

    private Fixtures fixtures;
    private Person admin;
    private Person owner;
    private Person staff;
    private Person member;
    private long club;
    private UUID clubId;

    @BeforeEach
    void setUp() {
        fixtures = new Fixtures(jdbc, tx);
        admin = person("관리자");
        jdbc.update("INSERT INTO service_admins (user_id) VALUES (?)", admin.id());
        owner = person("소유자");
        staff = person("운영진");
        member = person("부원");
        club = fixtures.club("크루", owner.id());
        clubId = publicId(club);
        fixtures.join(club, staff.id());
        fixtures.join(club, member.id());
        manager(club, staff);
    }

    @AfterEach
    void deleteSchools() {
        ClubTestSchools.delete(jdbc);
    }

    // --- 포지션

    @Test
    void 포지션은_통째로_저장하고_장르_순서를_지키며_프로필을_고쳐도_남는다() throws Exception {
        as(member, get("/me")).andExpect(jsonPath("$.position.genres", hasSize(0)))
                .andExpect(jsonPath("$.position.danceMajor").doesNotExist());
        position(member, "{\"danceMajor\":true,\"joinedYear\":2024,\"genres\":[\"POPPING\",\"HIPHOP\"]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.position.danceMajor").value(true))
                .andExpect(jsonPath("$.position.joinedYear").value(2024))
                .andExpect(jsonPath("$.position.genres[0]").value("POPPING"))
                .andExpect(jsonPath("$.position.genres[1]").value("HIPHOP"));
        // 이 칸을 모르는 앱의 프로필 고치기
        as(member, json(put("/me/profile"), "{\"nickname\":\"부원\",\"bio\":\"안녕\"}")).andExpect(status().isOk());
        as(member, get("/me")).andExpect(jsonPath("$.position.joinedYear").value(2024));
        position(member, "{\"genres\":[]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.position.joinedYear").doesNotExist());
    }

    @Test
    void 미래_연도와_올장르와_겹친_장르는_거절한다() throws Exception {
        // 시계는 2026-12-01
        position(member, "{\"joinedYear\":2026,\"genres\":[]}").andExpect(status().isOk());
        position(member, "{\"joinedYear\":2027,\"genres\":[]}").andExpect(status().isBadRequest());
        position(member, "{\"joinedYear\":1979,\"genres\":[]}").andExpect(status().isBadRequest());
        position(member, "{\"genres\":[\"ALL\"]}").andExpect(status().isBadRequest());
        position(member, "{\"genres\":[\"HIPHOP\",\"HIPHOP\"]}").andExpect(status().isBadRequest());
        // 서울은 이미 새해 (UTC 12-31 15:00)
        clock.advance(Duration.ofDays(30).plusHours(15));
        position(person("새로그인"), "{\"joinedYear\":2027,\"genres\":[]}").andExpect(status().isOk());
    }

    @Test
    void 부원_목록에는_기수와_장르만_나가고_탈퇴가_끝나면_지운다() throws Exception {
        position(member, "{\"danceMajor\":false,\"joinedYear\":2020,\"genres\":[\"KRUMP\"]}").andExpect(status().isOk());
        cohort(member, member, "23").andExpect(status().isNoContent());
        String body = as(staff, get("/clubs/" + clubId + "/members")).andExpect(status().isOk())
                .andExpect(jsonPath("$..[?(@.nickname=='부원')].cohort").value(23))
                .andExpect(jsonPath("$..[?(@.nickname=='부원')].genres[0]").value("KRUMP"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("danceMajor", "joinedYear");

        tx.executeWithoutResult(s -> events.publishEvent(new WithdrawalCompleted(member.id(), false, clock.instant())));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_positions", Long.class)).isZero();
        assertThat(cohortOf(member)).isNull();
    }

    // --- 기수

    @Test
    void 운영진이_기수를_바꾸면_한_번_알리고_본인이나_같은_값은_알리지_않는다() throws Exception {
        cohort(member, member, "22").andExpect(status().isNoContent());
        assertThat(notified("CLUB_COHORT_CHANGED")).isEmpty();
        cohort(staff, member, "23").andExpect(status().isNoContent());
        cohort(staff, member, "23").andExpect(status().isNoContent());
        assertThat(notified("CLUB_COHORT_CHANGED")).containsExactly(member.id());
        as(member, get("/me/notifications")).andExpect(jsonPath("$.items[0].body").value("운영진이 내 기수를 바꿨어요"))
                .andExpect(jsonPath("$.items[0].target.kind").value("CLUB_PROFILE"));
        clock.advance(Duration.ofMinutes(1));
        cohort(staff, member, "null").andExpect(status().isNoContent());
        as(member, get("/me/notifications")).andExpect(jsonPath("$.items[0].body").value("운영진이 내 기수를 바꿨어요"));
    }

    @Test
    void 기수는_본인과_그_동아리_권한자만_1에서_999까지() throws Exception {
        cohort(member, staff, "1").andExpect(status().isForbidden());
        cohort(member, member, "0").andExpect(status().isBadRequest());
        cohort(member, member, "1000").andExpect(status().isBadRequest());
        Person other = person("다른동아리");
        long otherClub = fixtures.club("다른크루", other.id());
        manager(otherClub, other);
        cohort(other, member, "1").andExpect(status().is4xxClientError());
        as(other, json(put("/clubs/" + publicId(otherClub) + "/members/" + member.login().userPublicId() + "/cohort"),
                "{\"cohort\":1}")).andExpect(status().isNotFound());
        assertThat(cohortOf(member)).isNull();
    }

    // --- 정기 연습 · 소모임

    @Test
    void 정기_연습은_요일_순으로_보이고_빠진_칸은_지금_값이며_예약은_생기지_않는다() throws Exception {
        profile(",\"smallGroup\":true,\"practiceTimes\":[{\"day\":\"FRIDAY\",\"startsAt\":\"22:00\",\"endsAt\":\"02:00\"},"
                + "{\"day\":\"MONDAY\",\"startsAt\":\"19:00\",\"endsAt\":\"21:30\"}]").andExpect(status().isOk());
        mockMvc.perform(get("/clubs/" + clubId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.smallGroup").value(true))
                .andExpect(jsonPath("$.practiceTimes[0].day").value("MONDAY"))
                .andExpect(jsonPath("$.practiceTimes[1].endsAt").value("02:00"));
        profile("").andExpect(status().isOk()).andExpect(jsonPath("$.smallGroup").value(true))
                .andExpect(jsonPath("$.practiceTimes", hasSize(2)));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservations", Long.class)).isZero();
        profile(",\"practiceTimes\":[]").andExpect(status().isOk()).andExpect(jsonPath("$.practiceTimes", hasSize(0)));
    }

    @Test
    void 정기_연습의_잘못된_시간은_거절한다() throws Exception {
        for (String time : List.of("\"19:05\",\"endsAt\":\"20:00\"", "\"24:00\",\"endsAt\":\"20:00\"", "\"19:00\",\"endsAt\":\"19:00\"")) {
            profile(",\"practiceTimes\":[{\"day\":\"MONDAY\",\"startsAt\":" + time + "}]").andExpect(status().isBadRequest());
        }
        String same = "{\"day\":\"MONDAY\",\"startsAt\":\"19:00\",\"endsAt\":\"20:00\"}";
        profile(",\"practiceTimes\":[" + same + "," + same + "]").andExpect(status().isBadRequest());
    }

    @Test
    void 소모임은_학교가_있어도_없어도_만들_수_있다() throws Exception {
        UUID school = ClubTestSchools.create(jdbc, "T-소모임대");
        create("CLUB", "락킹 모임", school, true).andExpect(status().isCreated()).andExpect(jsonPath("$.smallGroup").value(true));
        create("CREW", "동네 모임", null, true).andExpect(status().isCreated()).andExpect(jsonPath("$.smallGroup").value(true));
        create("CREW", "그냥 크루", null, false).andExpect(status().isCreated()).andExpect(jsonPath("$.smallGroup").value(false));
    }

    // --- 이름

    @Test
    void 띄어쓰기와_대소문자만_다른_이름은_같은_학교에서_막고_다른_곳이면_알려만_준다() throws Exception {
        UUID school = ClubTestSchools.create(jdbc, "T-이름대");
        create("CLUB", "Street Soul", school, false).andExpect(status().isCreated());
        create("CLUB", "streetsoul", school, false).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLUB_NAME_TAKEN"));
        as(member, get("/clubs/name-check").param("name", "STREET  SOUL").param("schoolId", school.toString()))
                .andExpect(jsonPath("$.taken").value(true)).andExpect(jsonPath("$.similar", hasSize(0)));
        as(member, get("/clubs/name-check").param("name", "streetsoul"))
                .andExpect(jsonPath("$.taken").value(false))
                .andExpect(jsonPath("$.similar[0].schoolName").value("T-이름대"));
        as(member, get("/clubs/name-check").param("name", "크 루").param("exceptClubId", clubId.toString()))
                .andExpect(jsonPath("$.similar", hasSize(0)));
        mockMvc.perform(get("/clubs/name-check").param("name", "크루")).andExpect(status().isUnauthorized());
    }

    @Test
    void 소유자는_30일에_한_번_바꾸고_되돌리기도_센다() throws Exception {
        rename(staff, "새 크루").andExpect(status().isForbidden());
        rename(owner, "크루").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM club_name_history", Long.class)).isZero();
        rename(owner, "새 크루").andExpect(status().isOk()).andExpect(jsonPath("$.name").value("새 크루"));
        assertThat(notified("CLUB_RENAMED")).containsExactly(staff.id(), member.id());
        as(member, get("/me/notifications")).andExpect(jsonPath("$.items[0].body").value("동아리 이름이 바뀌었어요"));
        // 같은 이름을 다시 보내면 그대로 성공
        rename(owner, "새 크루").andExpect(status().isOk());
        rename(owner, "크루").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLUB_NAME_CHANGE_TOO_SOON"))
                .andExpect(jsonPath("$.changeableAt").value("2026-12-31T00:00:00Z"));
        // 소유자가 바뀌어도 이어진다
        tx.executeWithoutResult(s -> jdbc.update("UPDATE clubs SET owner_user_id = ? WHERE id = ?", staff.id(), club));
        rename(staff, "크루").andExpect(status().isConflict());
        // 접근 토큰이 30분이라 기록 쪽을 옮긴다
        jdbc.update("UPDATE club_name_history SET created_at = created_at - interval '30 days'");
        rename(staff, "크루").andExpect(status().isOk());
    }

    @Test
    void 관리자는_30일_안에도_바꾸고_소유자의_횟수는_쓰지_않는다() throws Exception {
        rename(owner, "가짜 이름").andExpect(status().isOk());
        jdbc.update("DELETE FROM notifications");
        force(member, "크루", "가짜 이름", "이유").andExpect(status().isForbidden());
        force(admin, "크루", "가짜 이름", " ").andExpect(status().isBadRequest());
        force(admin, "크루", "크루", "이유").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLUB_NAME_CHANGED"));
        clock.advance(Duration.ofMinutes(1));
        force(admin, "크루", "가짜 이름", "사칭 신고").andExpect(status().isNoContent());
        assertThat(notified("CLUB_RENAMED")).containsExactly(owner.id(), staff.id(), member.id());
        as(admin, get("/admin/clubs/" + clubId + "/name")).andExpect(jsonPath("$.name").value("크루"))
                .andExpect(jsonPath("$.changes", hasSize(2)))
                .andExpect(jsonPath("$.changes[0].byAdmin").value(true))
                .andExpect(jsonPath("$.changes[0].reason").value("사칭 신고"));
        as(owner, get("/admin/clubs/" + clubId + "/name")).andExpect(status().isForbidden());
        // 소유자의 30일은 소유자가 바꾼 때부터
        rename(owner, "다른 이름").andExpect(jsonPath("$.changeableAt").value("2026-12-31T00:00:00Z"));
    }

    private ResultActions position(Person who, String body) throws Exception {
        return as(who, json(put("/me/position"), body));
    }

    private ResultActions cohort(Person who, Person target, String value) throws Exception {
        return as(who, json(put("/clubs/" + clubId + "/members/" + target.login().userPublicId() + "/cohort"),
                "{\"cohort\":" + value + "}"));
    }

    private ResultActions profile(String more) throws Exception {
        return as(staff, json(put("/clubs/" + clubId + "/profile"),
                "{\"region\":\"SEOUL\",\"genres\":[],\"recruiting\":false" + more + "}"));
    }

    private ResultActions create(String type, String name, UUID school, boolean smallGroup) throws Exception {
        return as(member, json(post("/clubs"), "{\"type\":\"%s\",\"name\":\"%s\",%s\"region\":\"SEOUL\",\"smallGroup\":%s}"
                .formatted(type, name, school == null ? "" : "\"schoolId\":\"" + school + "\",", smallGroup)));
    }

    private ResultActions rename(Person who, String name) throws Exception {
        return as(who, json(put("/clubs/" + clubId + "/name"), "{\"name\":\"" + name + "\"}"));
    }

    private ResultActions force(Person who, String name, String seen, String reason) throws Exception {
        return as(who, json(put("/admin/clubs/" + clubId + "/name"),
                "{\"name\":\"%s\",\"seenName\":\"%s\",\"reason\":\"%s\"}".formatted(name, seen, reason)));
    }

    private void manager(long club, Person person) {
        long role = jdbc.queryForObject("INSERT INTO club_roles (club_id, name) VALUES (?, ?) RETURNING id", Long.class, club,
                "운영" + person.id());
        for (String permission : List.of("CLUB_MANAGE", "MEMBER_MANAGE")) {
            jdbc.update("INSERT INTO club_role_permissions (role_id, permission) VALUES (?, ?)", role, permission);
        }
        jdbc.update("UPDATE club_memberships SET role_id = ? WHERE club_id = ? AND user_id = ?", role, club, person.id());
    }

    private Integer cohortOf(Person person) {
        return jdbc.queryForObject("SELECT cohort FROM club_memberships WHERE club_id = ? AND user_id = ?", Integer.class,
                club, person.id());
    }

    private UUID publicId(long id) {
        return jdbc.queryForObject("SELECT public_id FROM clubs WHERE id = ?", UUID.class, id);
    }

    private List<Long> notified(String type) {
        return jdbc.queryForList("SELECT user_id FROM notifications WHERE type = ? ORDER BY user_id", Long.class, type);
    }

    private Person person(String nickname) {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        jdbc.update("UPDATE users SET nickname = ? WHERE public_id = ?", nickname, login.userPublicId());
        return new Person(login, jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, login.userPublicId()));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private ResultActions as(Person who, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + who.login().accessToken()));
    }

    private record Person(TestTokens.Login login, long id) {
    }
}
