package scene.club;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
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
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;
import scene.user.WithdrawalCompleted;

/** 역할은 한 가지: 이름과 권한을 자유롭게 정하고 지운다 · 가입 기본 역할의 운영 권한 · 나뉜 권한을 모르는 옛 앱 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class})
@TruncateTables
class ClubRoleRulesApiTest {

    private static final List<String> ALL = java.util.Arrays.stream(ClubPermission.values()).map(Enum::name).toList();

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TestTokens testTokens;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    ApplicationEventPublisher events;

    private TestTokens.Login owner;
    private TestTokens.Login member;
    private String club;

    @BeforeEach
    void setUp() throws Exception {
        owner = login();
        club = createClub(owner);
        member = join("멤버");
    }

    // ── 역할 ──

    @Test
    void 새_역할에_모든_권한을_나눠_넣고_부원에게_주면_그_권한으로_일한다() throws Exception {
        for (String permission : ALL) {
            createRole(owner, permission, List.of(permission), 2).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.permissions[0]").value(permission));
        }
        give(owner, member, "예약 담당", "RESERVATION_APPROVE", "POST_WRITE");
        authed(get(path("")), member)
                .andExpect(jsonPath("$.myMembership.role.name").value("예약 담당"))
                .andExpect(jsonPath("$.myMembership.permissions.length()").value(2));
        // 나중에 더하고 빼도 된다
        updateRole(owner, roleNamed("예약 담당"), "총무", ALL, true).andExpect(status().isOk());
        updateRole(owner, roleNamed("총무"), "총무", List.of(), true).andExpect(status().isOk());
        updateRole(owner, roleNamed("총무"), "총무", List.of("CLUB_MANAGE"), true).andExpect(status().isOk());
        assertThat(permissions(roleNamed("총무"))).containsExactly("CLUB_MANAGE");
    }

    @Test
    void 처음_있는_역할도_이름을_바꾸고_지울_수_있고_이름에_못_쓰는_말이_없다() throws Exception {
        TestTokens.Login insider = join("운영진");
        updateRole(owner, roleNamed("운영진"), "티티", ALL, true).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("티티"));
        for (String name : List.of("운영진", "회장", "소유자")) {
            createRole(owner, name, List.of("CLUB_MANAGE"), 2).andExpect(status().isCreated());
        }
        // 지우면 그 역할의 부원은 가입 기본 역할이 되고, 소유자는 그대로 모든 권한을 가진다
        authed(delete(path("/roles/" + roleNamed("티티"))), owner).andExpect(status().isNoContent());
        assertThat(roleName(insider)).isEqualTo("멤버");
        authed(get(path("")), owner).andExpect(jsonPath("$.myMembership.owner").value(true))
                .andExpect(jsonPath("$.myMembership.permissions.length()").value(9));
        authed(delete(path("/roles/" + roleNamed("뷰어"))), owner).andExpect(status().isNoContent());
        // 가입하면 받는 역할은 다른 역할로 바꾼 뒤에 지운다
        expect(authed(delete(path("/roles/" + roleNamed("멤버"))), owner), 409, "ROLE_IS_DEFAULT_JOIN");
        createRole(owner, "와이비", List.of("POST_WRITE"), 2).andExpect(status().isCreated());
        joinSettings(owner, roleNamed("와이비")).andExpect(status().isOk());
        authed(delete(path("/roles/" + roleNamed("멤버"))), owner).andExpect(status().isNoContent());
        assertThat(roleName(insider)).isEqualTo("와이비");
    }

    @Test
    void 가입_기본_역할에는_운영_권한을_새로_넣을_수_없고_전부터_든_것은_두거나_뺀다() throws Exception {
        String joining = roleNamed("멤버");
        createRole(owner, "관리", List.of("CLUB_MANAGE"), 2).andExpect(status().isCreated());
        for (String permission : ALL.stream().filter(p -> !p.equals("POST_WRITE") && !p.equals("RESERVATION_CREATE")).toList()) {
            expect(updateRole(owner, joining, "멤버", List.of(permission), true), 409, "JOIN_ROLE_TOO_BROAD");
            updateRole(owner, roleNamed("관리"), "관리", List.of(permission), true).andExpect(status().isOk());
            expect(joinSettings(owner, roleNamed("관리")), 409, "JOIN_ROLE_TOO_BROAD");
        }
        // 규칙이 생기기 전에 넣어 둔 공지 작성
        jdbc.update("INSERT INTO club_role_permissions (role_id, permission) SELECT id, 'NOTICE_MANAGE' FROM club_roles "
                + "WHERE public_id = ?::uuid", joining);
        joinSettings(owner, joining).andExpect(status().isOk());
        updateRole(owner, joining, "부원", List.of("POST_WRITE", "NOTICE_MANAGE"), true).andExpect(status().isOk());
        expect(updateRole(owner, joining, "부원", List.of("NOTICE_MANAGE", "ITEM_MANAGE"), true), 409, "JOIN_ROLE_TOO_BROAD");
        updateRole(owner, joining, "부원", List.of("POST_WRITE"), true).andExpect(status().isOk());
        expect(updateRole(owner, joining, "부원", List.of("NOTICE_MANAGE"), true), 409, "JOIN_ROLE_TOO_BROAD");
    }

    @Test
    void 내게_없는_권한은_줄_수_없고_나보다_큰_사람과_내_역할은_바꿀_수_없다() throws Exception {
        TestTokens.Login chief = join("멤버");
        give(owner, chief, "부원 담당", "MEMBER_MANAGE", "POST_WRITE", "RESERVATION_CREATE");
        TestTokens.Login bigger = join("멤버");
        give(owner, bigger, "물품 담당", "ITEM_MANAGE");

        expect(createRole(chief, "물품", List.of("ITEM_MANAGE"), 2), 403, "FORBIDDEN");
        expect(assign(chief, member, roleNamed("물품 담당")), 403, "FORBIDDEN");
        expect(assign(chief, bigger, roleNamed("멤버")), 403, "FORBIDDEN");
        expect(updateRole(chief, roleNamed("물품 담당"), "이름만", List.of("ITEM_MANAGE"), true), 403, "FORBIDDEN");
        expect(authed(delete(path("/roles/" + roleNamed("물품 담당"))), chief), 403, "FORBIDDEN");
        expect(authed(delete(path("/members/" + bigger.userPublicId())), chief), 403, "FORBIDDEN");
        expect(updateRole(chief, roleNamed("부원 담당"), "나", List.of("MEMBER_MANAGE"), true), 403, "FORBIDDEN");
        expect(authed(delete(path("/roles/" + roleNamed("부원 담당"))), chief), 403, "FORBIDDEN");
        give(chief, member, "부원 부담당", "MEMBER_MANAGE");
        assertThat(roleName(member)).isEqualTo("부원 부담당");
    }

    @Test
    void 탈퇴를_마치면_전에_한_사람만_쓰던_역할의_기록에서_그_사람이_빠진다() throws Exception {
        long user = userId(member);
        jdbc.update("""
                INSERT INTO club_role_history (club_id, role_public_id, action, actor_user_id, name_after, member_user_id)
                SELECT club_id, public_id, 'CREATED', ?, '담당', ? FROM club_roles WHERE name = '멤버'""", userId(owner), user);
        authed(get(path("/history/roles")), owner)
                .andExpect(jsonPath("$.items[0].member.userId").value(member.userPublicId().toString()));
        tx.executeWithoutResult(s -> events.publishEvent(new WithdrawalCompleted(user, false, Instant.now())));
        authed(get(path("/history/roles")), owner).andExpect(jsonPath("$.items[0].member").doesNotExist());
    }

    // ── 나뉜 권한을 모르는 옛 앱 ──

    @Test
    void 옛_앱이_부모를_켜고_끄면_짝도_함께_바뀌고_그대로_두면_짝도_그대로다() throws Exception {
        String staff = roleNamed("운영진");
        // 끔: 옛 화면은 짝을 받은 그대로 돌려보낸다
        List<String> without = ALL.stream().filter(p -> !p.equals("RESOURCE_MANAGE") && !p.equals("NOTICE_MANAGE")).toList();
        updateRole(owner, staff, "운영진", without, false).andExpect(status().isOk());
        assertThat(permissions(staff)).doesNotContain("ITEM_MANAGE", "POST_MANAGE", "RESOURCE_MANAGE", "NOTICE_MANAGE");
        // 켬
        updateRole(owner, staff, "운영진", List.of("RESOURCE_MANAGE"), false).andExpect(status().isOk());
        assertThat(permissions(staff)).containsExactlyInAnyOrder("RESOURCE_MANAGE", "ITEM_MANAGE");
        // 그대로: 새 앱에서 뺀 짝을 옛 앱이 되살리지도, 새로 준 짝을 지우지도 않는다
        updateRole(owner, staff, "운영진", List.of("RESOURCE_MANAGE", "POST_MANAGE"), true).andExpect(status().isOk());
        updateRole(owner, staff, "운영진", List.of("RESOURCE_MANAGE", "ITEM_MANAGE", "MEMBER_MANAGE"), false)
                .andExpect(status().isOk());
        assertThat(permissions(staff)).containsExactlyInAnyOrder("RESOURCE_MANAGE", "POST_MANAGE", "MEMBER_MANAGE");

        expect(authed(put(path("/roles/" + staff)).contentType(MediaType.APPLICATION_JSON).content(ClubApiTest.json(
                Map.of("name", "운영진", "permissions", List.of(), "permissionsVersion", 3))), owner), 400, "VALIDATION_FAILED");
    }

    @Test
    void 옛_앱의_요청은_짝을_맞춘_뒤의_권한으로_검사한다() throws Exception {
        String staff = roleNamed("운영진");
        updateRole(owner, staff, "운영진", List.of(), true).andExpect(status().isOk());
        give(owner, member, "공간 담당", "MEMBER_MANAGE", "RESOURCE_MANAGE");
        expect(updateRole(member, staff, "운영진", List.of("RESOURCE_MANAGE"), false), 403, "FORBIDDEN");
        updateRole(member, staff, "운영진", List.of("RESOURCE_MANAGE"), true).andExpect(status().isOk());
        // 만들 때도 부모를 켜면 짝이 함께
        createRole(owner, "살림", List.of("RESOURCE_MANAGE"), null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.permissions.length()").value(2));
    }

    // ── 더 새 서버가 넣은, 이 서버가 모르는 권한 ──

    @Test
    void 모르는_권한이_있어도_화면이_열리고_역할을_고쳐도_그_행이_남는다() throws Exception {
        String staff = roleNamed("운영진");
        String check = jdbc.queryForObject("SELECT pg_get_constraintdef(oid) FROM pg_constraint "
                + "WHERE conname = 'club_role_permissions_permission_check'", String.class);
        jdbc.execute("ALTER TABLE club_role_permissions DROP CONSTRAINT club_role_permissions_permission_check");
        try {
            jdbc.update("INSERT INTO club_role_permissions (role_id, permission) SELECT id, 'FUTURE_MANAGE' FROM club_roles "
                    + "WHERE name <> '뷰어'");
            jdbc.update("""
                    INSERT INTO club_role_history (club_id, role_public_id, action, actor_user_id, name_before, name_after,
                                                   permissions_before, permissions_after)
                    VALUES (?, ?::uuid, 'UPDATED', ?, '가', '나', '{FUTURE_MANAGE}', '{POST_WRITE,FUTURE_MANAGE}')""", clubId(), staff,
                    userId(owner));
            authed(get(path("")), member).andExpect(status().isOk())
                    .andExpect(jsonPath("$.myMembership.permissions.length()").value(2));
            authed(get(path("/roles")), member).andExpect(jsonPath("$.items[1].permissions.length()").value(2));
            authed(get(path("/history/roles")), owner).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].before.permissions.length()").value(0))
                    .andExpect(jsonPath("$.items[0].after.permissions.length()").value(1));
            updateRole(owner, staff, "운영진", List.of("POST_WRITE"), true).andExpect(status().isOk());
            assertThat(permissions(staff)).containsExactlyInAnyOrder("POST_WRITE", "FUTURE_MANAGE");
        } finally {
            jdbc.update("DELETE FROM club_role_permissions WHERE permission = 'FUTURE_MANAGE'");
            jdbc.execute("ALTER TABLE club_role_permissions ADD CONSTRAINT club_role_permissions_permission_check " + check);
        }
    }

    // ── 도우미 ──

    /** 역할을 만들어 준다 */
    private void give(TestTokens.Login by, TestTokens.Login target, String name, String... permissions) throws Exception {
        createRole(by, name, List.of(permissions), 2).andExpect(status().isCreated());
        assign(by, target, roleNamed(name)).andExpect(status().isOk());
    }

    private ResultActions createRole(TestTokens.Login by, String name, List<String> permissions, Integer version)
            throws Exception {
        return authed(post(path("/roles")).contentType(MediaType.APPLICATION_JSON)
                .content(roleJson(name, permissions, version)), by);
    }

    private ResultActions updateRole(TestTokens.Login by, String role, String name, List<String> permissions,
            boolean splitAware) throws Exception {
        return authed(put(path("/roles/" + role)).contentType(MediaType.APPLICATION_JSON)
                .content(roleJson(name, permissions, splitAware ? 2 : null)), by);
    }

    private static String roleJson(String name, List<String> permissions, Integer version) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("name", name, "permissions", permissions));
        if (version != null) {
            body.put("permissionsVersion", version);
        }
        return ClubApiTest.json(body);
    }

    private ResultActions assign(TestTokens.Login by, TestTokens.Login target, String role) throws Exception {
        return authed(put(path("/members/roles")).contentType(MediaType.APPLICATION_JSON).content(ClubApiTest.json(
                Map.of("userIds", List.of(target.userPublicId().toString()), "roleId", role))), by);
    }

    private ResultActions joinSettings(TestTokens.Login by, String role) throws Exception {
        return authed(put(path("/join-settings")).contentType(MediaType.APPLICATION_JSON)
                .content(ClubApiTest.json(Map.of("joinPolicy", "APPROVAL", "defaultJoinRoleId", role))), by);
    }

    private String createClub(TestTokens.Login by) throws Exception {
        String location = authed(post("/clubs").contentType(MediaType.APPLICATION_JSON).content("""
                {"type":"CREW","name":"역할크루","region":"SEOUL"}"""), by)
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        return location.substring("/clubs/".length());
    }

    private TestTokens.Login join(String role) {
        TestTokens.Login login = login();
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                SELECT r.club_id, ?, 'ACTIVE', r.id, now() FROM club_roles r WHERE r.public_id = ?::uuid""", userId(login),
                roleNamed(role));
        return login;
    }

    private String roleNamed(String name) {
        return jdbc.queryForObject("SELECT public_id::text FROM club_roles WHERE name = ?", String.class, name);
    }

    private String roleName(TestTokens.Login login) {
        return jdbc.queryForObject("SELECT r.name FROM club_memberships m JOIN club_roles r ON r.id = m.role_id "
                + "WHERE m.user_id = ?", String.class, userId(login));
    }

    private List<String> permissions(String role) {
        return jdbc.queryForList("SELECT p.permission FROM club_role_permissions p JOIN club_roles r ON r.id = p.role_id "
                + "WHERE r.public_id = ?::uuid", String.class, role);
    }

    private long clubId() {
        return jdbc.queryForObject("SELECT id FROM clubs WHERE public_id = ?", Long.class, UUID.fromString(club));
    }

    private long userId(TestTokens.Login login) {
        return jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, login.userPublicId());
    }

    private String path(String rest) {
        return "/clubs/" + club + rest;
    }

    private TestTokens.Login login() {
        return testTokens.login(UserStatus.ACTIVE, ClientType.APP);
    }

    private ResultActions authed(MockHttpServletRequestBuilder request, TestTokens.Login login) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken()));
    }

    private static ResultActions expect(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
    }
}
