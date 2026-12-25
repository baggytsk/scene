package scene.club;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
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

/** 서비스 관리자의 소유권 복구 (FN-51) */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class OwnerRecoveryApiTest {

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
        admin = admin("관리자");
        owner = person("소유자", UserStatus.SUSPENDED);
        staff = person("운영진");
        member = person("부원");
        club = fixtures.club("크루", owner.id());
        clubId = jdbc.queryForObject("SELECT public_id FROM clubs WHERE id = ?", UUID.class, club);
        fixtures.join(club, staff.id());
        fixtures.join(club, member.id());
        staffRole(staff);
    }

    @Test
    void 운영진에게_넘기고_이전_소유자와_운영진에게_알린다() throws Exception {
        Person otherStaff = person("다른운영진");
        fixtures.join(club, otherStaff.id());
        staffRole(otherStaff);
        as(admin, get(path())).andExpect(status().isOk())
                .andExpect(jsonPath("$.clubName").value("크루"))
                .andExpect(jsonPath("$.owner.nickname").value("소유자"))
                .andExpect(jsonPath("$.owner.status").value("SUSPENDED"))
                .andExpect(jsonPath("$.owner.lastSeen").value("2026-12-01"))
                .andExpect(jsonPath("$.staffOnly").value(true))
                .andExpect(jsonPath("$.candidates", hasSize(2)))
                .andExpect(jsonPath("$.candidates[0].nickname").value("운영진"));

        recover(staff, owner, " 연락이 끊김 ").andExpect(status().isNoContent());

        assertThat(ownerId()).isEqualTo(staff.id());
        assertThat(jdbc.queryForObject("SELECT status FROM club_memberships WHERE club_id = ? AND user_id = ?", String.class,
                club, owner.id())).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM membership_history WHERE club_id = ? AND user_id = ? AND action = 'OWNER_TRANSFERRED'
                AND actor_user_id IS NULL AND reason IS NULL""", Long.class, club, staff.id())).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT admin_user_id, subject_user_id, previous_user_id, reason FROM admin_actions"))
                .containsEntry("admin_user_id", admin.id()).containsEntry("subject_user_id", staff.id())
                .containsEntry("previous_user_id", owner.id()).containsEntry("reason", "연락이 끊김");
        assertThat(notified("CLUB_OWNER_ASSIGNED")).containsExactly(staff.id());
        assertThat(notified("CLUB_OWNER_CHANGED")).contains(otherStaff.id()).doesNotContain(staff.id(), member.id(), admin.id());
        as(otherStaff, get("/me/notifications")).andExpect(jsonPath("$.items[0].body").value(
                "SCENE 운영팀이 동아리 소유자를 바꿨어요. 궁금한 점은 문의해 주세요"));
    }

    @Test
    void 운영진이_있으면_일반_부원과_정지된_운영진은_고를_수_없다() throws Exception {
        Person suspended = person("정지운영진", UserStatus.SUSPENDED);
        fixtures.join(club, suspended.id());
        staffRole(suspended);
        for (Person wrong : List.of(member, suspended, admin, owner)) {
            recover(wrong, owner, "이유").andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("NEW_OWNER_NOT_ALLOWED"));
        }
        assertThat(ownerId()).isEqualTo(owner.id());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_actions", Long.class)).isZero();
    }

    @Test
    void 운영진이_없으면_부원_전체에서_고른다() throws Exception {
        jdbc.update("DELETE FROM club_role_permissions");
        as(admin, get(path())).andExpect(jsonPath("$.staffOnly").value(false)).andExpect(jsonPath("$.candidates", hasSize(2)));
        recover(member, owner, "이유").andExpect(status().isNoContent());
        assertThat(ownerId()).isEqualTo(member.id());
    }

    @Test
    void 그새_소유자가_바뀌었거나_지운_동아리면_멈춘다() throws Exception {
        recover(staff, member, "이유").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLUB_OWNER_CHANGED"));
        recover(staff, owner, "  ").andExpect(status().isBadRequest());
        recover(staff, owner, "씨발").andExpect(status().isBadRequest());
        jdbc.update("UPDATE clubs SET deleted_at = now(), owner_user_id = NULL WHERE id = ?", club);
        recover(staff, owner, "이유").andExpect(status().isNotFound());
        as(admin, get(path())).andExpect(status().isNotFound());
    }

    @Test
    void 관리자가_아니면_보지도_바꾸지도_못한다() throws Exception {
        as(staff, get(path())).andExpect(status().isForbidden());
        as(staff, body(staff, owner, "이유")).andExpect(status().isForbidden());
        mockMvc.perform(get(path())).andExpect(status().isUnauthorized());
    }

    private String path() {
        return "/admin/clubs/" + clubId + "/owner-recovery";
    }

    private ResultActions recover(Person next, Person seen, String reason) throws Exception {
        return as(admin, body(next, seen, reason));
    }

    private MockHttpServletRequestBuilder body(Person next, Person seen, String reason) {
        return post(path()).contentType(MediaType.APPLICATION_JSON).content("""
                {"newOwnerId":"%s","currentOwnerId":"%s","reason":"%s"}"""
                .formatted(next.login().userPublicId(), seen.login().userPublicId(), reason));
    }

    private void staffRole(Person person) {
        long role = jdbc.queryForObject("INSERT INTO club_roles (club_id, name) VALUES (?, ?) RETURNING id", Long.class, club,
                "운영" + person.id());
        jdbc.update("INSERT INTO club_role_permissions (role_id, permission) VALUES (?, 'CLUB_MANAGE')", role);
        jdbc.update("UPDATE club_memberships SET role_id = ? WHERE club_id = ? AND user_id = ?", role, club, person.id());
    }

    private long ownerId() {
        return jdbc.queryForObject("SELECT owner_user_id FROM clubs WHERE id = ?", Long.class, club);
    }

    private List<Long> notified(String type) {
        return jdbc.queryForList("SELECT user_id FROM notifications WHERE type = ? ORDER BY user_id", Long.class, type);
    }

    private Person person(String nickname) {
        return person(nickname, UserStatus.ACTIVE);
    }

    private Person person(String nickname, UserStatus status) {
        TestTokens.Login login = testTokens.login(status, ClientType.APP);
        jdbc.update("UPDATE users SET nickname = ? WHERE public_id = ?", nickname, login.userPublicId());
        return new Person(login, jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, login.userPublicId()));
    }

    private Person admin(String nickname) {
        Person person = person(nickname);
        jdbc.update("INSERT INTO service_admins (user_id) VALUES (?)", person.id());
        return person;
    }

    private ResultActions as(Person who, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + who.login().accessToken()));
    }

    private record Person(TestTokens.Login login, long id) {
    }
}
