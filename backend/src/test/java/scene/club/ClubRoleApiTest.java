package scene.club;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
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
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 역할 목록 · 만들기 · 바꾸기 · 지우기 · 가입 설정 · 여러 명 역할 지정 · 소유자 넘기기 · 기록 · 미리보기의 내 권한 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class})
@TruncateTables
class ClubRoleApiTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TestTokens testTokens;

    // ── 역할 목록 ──

    @Test
    void 역할_목록은_부원만_보고_권한_부원_수_가입_기본_역할이_나온다() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        joinAs(club, login(), ClubCreationService.MEMBER_ROLE);
        TestTokens.Login viewer = login();
        joinAs(club, viewer, ClubCreationService.VIEWER_ROLE);

        authed(get("/clubs/" + club + "/roles"), viewer)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].name").value("운영진"))
                .andExpect(jsonPath("$.items[0].permissions.length()").value(9))
                .andExpect(jsonPath("$.items[0].staff").value(true))
                .andExpect(jsonPath("$.items[1].staff").value(false))
                .andExpect(jsonPath("$.items[0].memberCount").value(1))
                .andExpect(jsonPath("$.items[1].name").value("멤버"))
                .andExpect(jsonPath("$.items[1].permissions[0]").value("POST_WRITE"))
                .andExpect(jsonPath("$.items[1].defaultJoin").value(true))
                .andExpect(jsonPath("$.items[2].permissions.length()").value(0))
                .andExpect(jsonPath("$.items[2].memberCount").value(1));
        expectProblem(authed(get("/clubs/" + club + "/roles"), login()), 403, "FORBIDDEN");
    }

    // ── 순서 ──

    @Test
    void 역할_순서를_정하면_역할과_부원_목록이_그_순서로_나오고_새_역할은_맨_뒤에_온다() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        joinAs(club, login(), ClubCreationService.MEMBER_ROLE);
        TestTokens.Login viewer = login();
        joinAs(club, viewer, ClubCreationService.VIEWER_ROLE);
        String staff = roleId(club, "운영진");
        String member = roleId(club, ClubCreationService.MEMBER_ROLE);
        String view = roleId(club, ClubCreationService.VIEWER_ROLE);

        expectProblem(orderRoles(viewer, club, view, member, staff), 403, "FORBIDDEN");
        orderRoles(owner, club, view, staff, member).andExpect(status().isNoContent());
        String added = createRoleId(owner, club, "새 역할", List.of());

        authed(get("/clubs/" + club + "/roles"), owner)
                .andExpect(jsonPath("$.items[*].roleId").value(Matchers.contains(view, staff, member, added)));
        authed(get("/clubs/" + club + "/members"), owner)
                .andExpect(jsonPath("$.items[*].role.roleId").value(Matchers.contains(view, staff, member)));

        // 빠졌거나 겹치거나 모르는 역할이 있으면 바꾸지 않는다
        expectProblem(orderRoles(owner, club, member, staff, view), 409, "ROLES_CHANGED");
        expectProblem(orderRoles(owner, club, member, staff, view, view), 409, "ROLES_CHANGED");
        expectProblem(orderRoles(owner, club, member, staff, view, UUID.randomUUID().toString()), 409,
                "ROLES_CHANGED");
    }

    private ResultActions orderRoles(TestTokens.Login login, String club, String... roles) throws Exception {
        return authed(put("/clubs/" + club + "/roles/order").contentType(MediaType.APPLICATION_JSON)
                .content(ClubApiTest.json(Map.of("roleIds", List.of(roles)))), login);
    }

    // ── 만들기 · 바꾸기 ──

    @Test
    void 역할을_만들면_201과_기록이_남고_같은_이름은_409() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);

        createRole(owner, club, "회계", List.of("RESERVATION_CREATE", "POST_WRITE"))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, Matchers.startsWith("/clubs/" + club + "/roles/")))
                .andExpect(jsonPath("$.name").value("회계"))
                .andExpect(jsonPath("$.permissions[0]").value("POST_WRITE"))
                .andExpect(jsonPath("$.permissions[1]").value("RESERVATION_CREATE"))
                .andExpect(jsonPath("$.memberCount").value(0));
        expectProblem(createRole(owner, club, "멤버", List.of()), 409, "ROLE_NAME_TAKEN");
        expectProblem(createRole(owner, club, "", List.of()), 400, "VALIDATION_FAILED");
        expectProblem(createRole(owner, club, "가".repeat(21), List.of()), 400, "VALIDATION_FAILED");

        assertThat(jdbc.queryForMap("""
                        SELECT action, name_after, array_to_string(permissions_after, ',') AS perms, name_before
                        FROM club_role_history WHERE club_id = ?""", clubId(club)))
                .containsEntry("action", "CREATED").containsEntry("name_after", "회계")
                .containsEntry("perms", "POST_WRITE,RESERVATION_CREATE").containsEntry("name_before", null);
    }

    @Test
    void 내게_없는_권한은_넣을_수_없고_넓은_역할은_고칠_수_없다() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        String manage = createRoleId(owner, club, "부원관리", List.of("MEMBER_MANAGE", "POST_WRITE"));
        TestTokens.Login manager = login();
        joinAs(club, manager, "부원관리");

        // 규칙 A: 내 권한 밖
        expectProblem(createRole(manager, club, "공지", List.of("NOTICE_MANAGE")), 403, "FORBIDDEN");
        // 같은 권한까지는 나눠 줄 수 있다
        createRole(manager, club, "글쓰기", List.of("POST_WRITE")).andExpect(status().isCreated());
        // 규칙 B: 손대는 역할(운영진)이 내 권한보다 넓다
        expectProblem(updateRole(manager, club, roleId(club, "운영진"), "운영진", List.of()), 403, "FORBIDDEN");
        expectProblem(deleteRole(manager, club, roleId(club, "운영진")), 403, "FORBIDDEN");
        // 규칙 C: 내 역할은 내가 못 고친다 (소유자는 고친다)
        expectProblem(updateRole(manager, club, manage, "관리", List.of("MEMBER_MANAGE")), 403, "FORBIDDEN");
        updateRole(owner, club, manage, "관리", List.of("MEMBER_MANAGE")).andExpect(status().isOk());
        // 없는 역할 · 다른 동아리 역할
        String other = club(login());
        expectProblem(updateRole(owner, club, roleId(other, "멤버"), "x", List.of()), 404, "ROLE_NOT_FOUND");
        expectProblem(deleteRole(owner, club, UUID.randomUUID().toString()), 404, "ROLE_NOT_FOUND");
        // 멤버는 역할 관리 권한이 없다
        TestTokens.Login member = login();
        joinAs(club, member, ClubCreationService.MEMBER_ROLE);
        expectProblem(createRole(member, club, "x", List.of()), 403, "FORBIDDEN");
    }

    @Test
    void 역할을_바꾸면_권한은_차이만_반영되고_기록이_남고_같은_이름은_409() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        String role = createRoleId(owner, club, "회계", List.of("POST_WRITE", "NOTICE_MANAGE"));
        long keptRow = jdbc.queryForObject("""
                SELECT count(*) FROM club_role_permissions p JOIN club_roles r ON r.id = p.role_id
                WHERE r.public_id = ?::uuid AND p.permission = 'POST_WRITE'""", Long.class, role);
        assertThat(keptRow).isEqualTo(1);

        updateRole(owner, club, role, "총무", List.of("POST_WRITE", "RESERVATION_CREATE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("총무"))
                .andExpect(jsonPath("$.permissions.length()").value(2));
        assertThat(permissions(role)).containsExactly("POST_WRITE", "RESERVATION_CREATE");
        Map<String, Object> updated = jdbc.queryForMap("""
                SELECT name_before, name_after, array_to_string(permissions_before, ',') AS before,
                       array_to_string(permissions_after, ',') AS after
                FROM club_role_history WHERE action = 'UPDATED'""");
        assertThat(updated).containsEntry("name_before", "회계").containsEntry("name_after", "총무")
                .containsEntry("before", "POST_WRITE,NOTICE_MANAGE")
                .containsEntry("after", "POST_WRITE,RESERVATION_CREATE");

        // 바뀐 게 없으면 기록 없음
        updateRole(owner, club, role, "총무", List.of("RESERVATION_CREATE", "POST_WRITE")).andExpect(status().isOk());
        assertThat(count("club_role_history WHERE action = 'UPDATED'")).isEqualTo(1);
        // 이름 바꾸기로 같은 이름 (대소문자 무시)
        createRole(owner, club, "Crew", List.of()).andExpect(status().isCreated());
        expectProblem(updateRole(owner, club, role, "crew", List.of()), 409, "ROLE_NAME_TAKEN");
    }

    @Test
    void 가입_기본_역할에는_관리_권한을_넣을_수_없다_소유자도() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        expectProblem(updateRole(owner, club, roleId(club, "멤버"), "멤버", List.of("MEMBER_MANAGE")), 409,
                "JOIN_ROLE_TOO_BROAD");
        createRoleId(owner, club, "관리", List.of("MEMBER_MANAGE"));
        expectProblem(joinSettings(owner, club, "AUTO", roleId(club, "관리")), 409, "JOIN_ROLE_TOO_BROAD");
    }

    // ── 지우기 ──

    @Test
    void 역할을_지우면_소유자를_포함한_부원이_가입_기본_역할로_옮겨지고_기록이_이어진다() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        TestTokens.Login manager = login();
        String managerRole = createRoleId(owner, club, "집행부",
                List.of("POST_WRITE", "NOTICE_MANAGE", "MEMBER_MANAGE"));
        joinAs(club, manager, "집행부");
        jdbc.update("UPDATE club_memberships SET role_id = (SELECT id FROM club_roles WHERE public_id = ?::uuid) "
                + "WHERE user_id = ?", managerRole, userId(owner));

        expectProblem(deleteRole(owner, club, roleId(club, "멤버")), 409, "ROLE_IS_DEFAULT_JOIN");
        deleteRole(owner, club, managerRole).andExpect(status().isNoContent());

        assertThat(roleName(club, owner)).isEqualTo("멤버");
        assertThat(roleName(club, manager)).isEqualTo("멤버");
        assertThat(jdbc.queryForList("""
                        SELECT from_role_name || '>' || to_role_name FROM membership_history
                        WHERE club_id = ? AND action = 'ROLE_CHANGED' AND from_role_id IS NULL""",
                String.class, clubId(club))).containsExactly("집행부>멤버", "집행부>멤버");
        assertThat(jdbc.queryForMap("""
                        SELECT role_public_id::text AS role, name_before, array_length(permissions_before, 1) AS n
                        FROM club_role_history WHERE action = 'DELETED'"""))
                .containsEntry("role", managerRole).containsEntry("name_before", "집행부").containsEntry("n", 3);
        assertThat(count("club_role_permissions p JOIN club_roles r ON r.id = p.role_id WHERE r.public_id = '"
                + managerRole + "'")).isZero();
    }

    @Test
    void 가입_기본_역할이_내_권한보다_넓으면_다른_역할도_지울_수_없다() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        String broad = createRoleId(owner, club, "예약만", List.of("RESERVATION_CREATE"));
        joinSettings(owner, club, "APPROVAL", broad).andExpect(status().isOk());
        createRoleId(owner, club, "관리", List.of("MEMBER_MANAGE"));
        TestTokens.Login manager = login();
        joinAs(club, manager, "관리");
        joinAs(club, login(), ClubCreationService.VIEWER_ROLE);

        expectProblem(deleteRole(manager, club, roleId(club, "뷰어")), 403, "FORBIDDEN");
        assertThat(count("club_roles WHERE name = '뷰어'")).isEqualTo(1);
    }

    // ── 가입 설정 ──

    @Test
    void 가입_설정을_바꾸면_다음_신청이_그대로_따르고_내_권한_밖_역할은_403() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        String viewer = roleId(club, "뷰어");
        joinSettings(owner, club, "AUTO", viewer)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.joinPolicy").value("AUTO"))
                .andExpect(jsonPath("$.defaultJoinRoleId").value(viewer));

        jdbc.update("UPDATE clubs SET recruiting = true WHERE public_id = ?::uuid", club);
        TestTokens.Login applicant = login();
        jdbc.update("UPDATE users SET real_name = '홍길동' WHERE public_id = ?", applicant.userPublicId());
        authed(post("/clubs/" + club + "/applications").contentType(MediaType.APPLICATION_JSON)
                .content("{\"agreed\":true}"),
                applicant).andExpect(jsonPath("$.status").value("ACTIVE"));
        assertThat(roleName(club, applicant)).isEqualTo("뷰어");

        createRoleId(owner, club, "관리", List.of("MEMBER_MANAGE"));
        String approver = createRoleId(owner, club, "예약", List.of("RESERVATION_APPROVE"));
        TestTokens.Login manager = login();
        joinAs(club, manager, "관리");
        expectProblem(joinSettings(manager, club, "APPROVAL", approver), 403, "FORBIDDEN");
        expectProblem(joinSettings(manager, club, "APPROVAL", roleId(club(login()), "멤버")), 404,
                "ROLE_NOT_FOUND");
        joinSettings(manager, club, "APPROVAL", roleId(club, "뷰어")).andExpect(status().isOk());
    }

    // ── 여러 명 역할 지정 ──

    @Test
    void 여러_명을_한_번에_OB로_바꾸면_이력이_남고_글쓰기_권한이_사라진다() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        updateRole(owner, club, roleId(club, "뷰어"), "OB", List.of()).andExpect(status().isOk());
        TestTokens.Login a = login();
        TestTokens.Login b = login();
        TestTokens.Login c = login();
        joinAs(club, a, "멤버");
        joinAs(club, b, "멤버");
        joinAs(club, c, "OB");

        assign(owner, club, List.of(a, b, c), roleId(club, "OB"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(2));
        assertThat(roleName(club, a)).isEqualTo("OB");
        assertThat(roleName(club, b)).isEqualTo("OB");
        assertThat(count("membership_history WHERE action = 'ROLE_CHANGED' AND to_role_name = 'OB'"))
                .isEqualTo(2);
        authed(get("/clubs/" + club), a)
                .andExpect(jsonPath("$.myMembership.role.name").value("OB"))
                .andExpect(jsonPath("$.myMembership.permissions.length()").value(0));
    }

    @Test
    void 하나라도_안_되면_아무도_바뀌지_않는다() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        createRoleId(owner, club, "관리", List.of("MEMBER_MANAGE", "POST_WRITE", "RESERVATION_CREATE"));
        TestTokens.Login manager = login();
        joinAs(club, manager, "관리");
        TestTokens.Login member = login();
        joinAs(club, member, "멤버");
        TestTokens.Login staff = login();
        joinAs(club, staff, "운영진");
        String viewer = roleId(club, "뷰어");

        expectProblem(assign(manager, club, List.of(member, manager), viewer), 400, "VALIDATION_FAILED");
        expectProblem(assign(manager, club, List.of(member, login()), viewer), 404, "MEMBER_NOT_FOUND");
        expectProblem(assign(manager, club, List.of(member, owner), viewer), 409, "OWNER_PROTECTED");
        // 지금 역할(운영진)이 내 권한보다 넓은 부원
        expectProblem(assign(manager, club, List.of(member, staff), viewer), 403, "FORBIDDEN");
        // 새 역할이 내 권한보다 넓음
        expectProblem(assign(manager, club, List.of(member), roleId(club, "운영진")), 403, "FORBIDDEN");
        assertThat(roleName(club, member)).isEqualTo("멤버");
        assertThat(count("membership_history WHERE action = 'ROLE_CHANGED'")).isZero();

        expectProblem(authed(put("/clubs/" + club + "/members/roles").contentType(MediaType.APPLICATION_JSON)
                .content(ClubApiTest.json(Map.of("userIds", List.of(), "roleId", viewer))), manager), 400,
                "VALIDATION_FAILED");
        List<String> many = java.util.stream.IntStream.range(0, 101).mapToObj(i -> UUID.randomUUID().toString())
                .toList();
        expectProblem(authed(put("/clubs/" + club + "/members/roles").contentType(MediaType.APPLICATION_JSON)
                .content(ClubApiTest.json(Map.of("userIds", many, "roleId", viewer))), manager), 400,
                "VALIDATION_FAILED");
        assign(manager, club, List.of(member), viewer).andExpect(jsonPath("$.changed").value(1));
    }

    // ── 소유자 넘기기 ──

    @Test
    void 소유자를_넘기면_받는_사람이_소유자가_되고_이전_소유자는_고른_역할로_남아_나갈_수_있다() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        TestTokens.Login next = login();
        joinAs(club, next, "멤버");

        expectProblem(transfer(next, club, owner, null), 403, "FORBIDDEN");
        expectProblem(transfer(owner, club, owner, null), 400, "VALIDATION_FAILED");
        expectProblem(transfer(owner, club, login(), null), 404, "MEMBER_NOT_FOUND");
        TestTokens.Login suspended = login();
        joinAs(club, suspended, "멤버");
        jdbc.update("UPDATE users SET status = 'SUSPENDED' WHERE public_id = ?", suspended.userPublicId());
        expectProblem(transfer(owner, club, suspended, null), 404, "MEMBER_NOT_FOUND");

        transfer(owner, club, next, roleId(club, "멤버")).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT owner_user_id FROM clubs WHERE public_id = ?::uuid", Long.class,
                club)).isEqualTo(userId(next));
        assertThat(roleName(club, owner)).isEqualTo("멤버");
        assertThat(jdbc.queryForList("SELECT action FROM membership_history WHERE club_id = ? ORDER BY id",
                String.class, clubId(club))).endsWith("OWNER_TRANSFERRED", "ROLE_CHANGED");
        authed(get("/clubs/" + club), next)
                .andExpect(jsonPath("$.myMembership.owner").value(true))
                .andExpect(jsonPath("$.myMembership.permissions.length()").value(9));

        authed(delete("/clubs/" + club + "/members/me"), owner).andExpect(status().isNoContent());
        expectProblem(authed(delete("/clubs/" + club + "/members/me"), next), 409, "OWNER_PROTECTED");
    }

    @Test
    void 넘길_때_역할을_고르지_않으면_이전_소유자는_지금_역할_그대로() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        TestTokens.Login next = login();
        joinAs(club, next, "멤버");
        transfer(owner, club, next, null).andExpect(status().isNoContent());
        assertThat(roleName(club, owner)).isEqualTo("운영진");
        assertThat(count("membership_history WHERE action = 'ROLE_CHANGED'")).isZero();
    }

    // ── 기록 ──

    @Test
    void 기록은_운영진만_최근순으로_보고_커서로_끝까지_읽는다() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        TestTokens.Login a = login();
        joinAs(club, a, "멤버");
        String viewer = roleId(club, "뷰어");
        assign(owner, club, List.of(a), viewer).andExpect(status().isOk());
        assign(owner, club, List.of(a), roleId(club, "멤버")).andExpect(status().isOk());
        assign(owner, club, List.of(a), viewer).andExpect(status().isOk());

        // 이력: CREATED(소유자) + ROLE_CHANGED 3개
        String first = authed(get("/clubs/" + club + "/history/members?size=2"), owner)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].action").value("ROLE_CHANGED"))
                .andExpect(jsonPath("$.items[0].toRole.name").value("뷰어"))
                .andExpect(jsonPath("$.items[0].toRole.roleId").value(viewer))
                .andExpect(jsonPath("$.items[0].actor.userId").value(owner.userPublicId().toString()))
                .andExpect(jsonPath("$.items[0].user.userId").value(a.userPublicId().toString()))
                .andExpect(jsonPath("$.nextCursor").isString())
                .andReturn().getResponse().getContentAsString();
        String cursor = JsonPath.read(first, "$.nextCursor");
        authed(get("/clubs/" + club + "/history/members?size=2&cursor=" + cursor), owner)
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[1].action").value("CREATED"))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
        authed(get("/clubs/" + club + "/history/members?userId=" + owner.userPublicId()), owner)
                .andExpect(jsonPath("$.items.length()").value(1));
        expectProblem(authed(get("/clubs/" + club + "/history/members?cursor=abc"), owner), 400,
                "VALIDATION_FAILED");
        expectProblem(authed(get("/clubs/" + club + "/history/members"), a), 403, "FORBIDDEN");

        String role = createRoleId(owner, club, "회계", List.of());
        deleteRole(owner, club, role).andExpect(status().isNoContent());
        authed(get("/clubs/" + club + "/history/roles"), owner)
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].action").value("DELETED"))
                .andExpect(jsonPath("$.items[0].roleId").value(role))
                .andExpect(jsonPath("$.items[0].before.name").value("회계"))
                .andExpect(jsonPath("$.items[0].after").doesNotExist())
                .andExpect(jsonPath("$.items[1].roleId").value(role))
                .andExpect(jsonPath("$.items[1].after.permissions.length()").value(0));
    }

    // ── 미리보기의 내 권한 ──

    @Test
    void 미리보기는_활동일_때만_역할과_권한을_싣는다() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        TestTokens.Login member = login();
        joinAs(club, member, "멤버");
        authed(get("/clubs/" + club), member)
                .andExpect(jsonPath("$.myMembership.owner").value(false))
                .andExpect(jsonPath("$.myMembership.role.name").value("멤버"))
                .andExpect(jsonPath("$.myMembership.permissions[0]").value("POST_WRITE"))
                .andExpect(jsonPath("$.myMembership.permissions[1]").value("RESERVATION_CREATE"));
        authed(get("/clubs/" + club), owner)
                .andExpect(jsonPath("$.myMembership.owner").value(true));

        jdbc.update("UPDATE clubs SET recruiting = true WHERE public_id = ?::uuid", club);
        TestTokens.Login applicant = login();
        jdbc.update("UPDATE users SET real_name = '홍길동' WHERE public_id = ?", applicant.userPublicId());
        authed(post("/clubs/" + club + "/applications").contentType(MediaType.APPLICATION_JSON)
                .content("{\"agreed\":true}"),
                applicant).andExpect(status().isCreated());
        authed(get("/clubs/" + club), applicant)
                .andExpect(jsonPath("$.myMembership.status").value("PENDING"))
                .andExpect(jsonPath("$.myMembership.role").doesNotExist())
                .andExpect(jsonPath("$.myMembership.permissions").doesNotExist());
    }

    @Test
    void 비로그인은_401_정지_회원은_403() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        mockMvc.perform(get("/clubs/" + club + "/roles")).andExpect(status().isUnauthorized());
        TestTokens.Login suspended = testTokens.login(UserStatus.SUSPENDED, ClientType.APP);
        expectProblem(createRole(suspended, club, "x", List.of()), 403, "ACCOUNT_SUSPENDED");
    }

    // ── 도우미 ──

    private TestTokens.Login login() {
        return testTokens.login(UserStatus.ACTIVE, ClientType.APP);
    }

    private String club(TestTokens.Login owner) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("type", "CREW", "name", "크루" + UUID.randomUUID()
                .toString().substring(0, 6), "region", "SEOUL"));
        String location = authed(post("/clubs").contentType(MediaType.APPLICATION_JSON)
                .content(ClubApiTest.json(body)), owner)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        return location.substring("/clubs/".length());
    }

    private ResultActions createRole(TestTokens.Login login, String club, String name, List<String> permissions)
            throws Exception {
        return authed(post("/clubs/" + club + "/roles").contentType(MediaType.APPLICATION_JSON)
                .content(ClubApiTest.json(Map.of("name", name, "permissions", permissions))), login);
    }

    /** 운영 권한이 든 역할은 API로 못 만든다. 규칙이 생기기 전에 만든 역할처럼 바로 넣는다 */
    private String createRoleId(TestTokens.Login login, String club, String name, List<String> permissions)
            throws Exception {
        if (permissions.stream().anyMatch(p -> !p.equals("POST_WRITE") && !p.equals("RESERVATION_CREATE"))) {
            String role = jdbc.queryForObject("""
                    INSERT INTO club_roles (club_id, name) SELECT id, ? FROM clubs WHERE public_id = ?::uuid
                    RETURNING public_id::text""", String.class, name, club);
            permissions.forEach(p -> jdbc.update("INSERT INTO club_role_permissions (role_id, permission) "
                    + "SELECT id, ? FROM club_roles WHERE public_id = ?::uuid", p, role));
            return role;
        }
        String body = createRole(login, club, name, permissions).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.roleId");
    }

    private ResultActions updateRole(TestTokens.Login login, String club, String role, String name,
            List<String> permissions) throws Exception {
        return authed(put("/clubs/" + club + "/roles/" + role).contentType(MediaType.APPLICATION_JSON)
                .content(ClubApiTest.json(Map.of("name", name, "permissions", permissions))), login);
    }

    private ResultActions deleteRole(TestTokens.Login login, String club, String role) throws Exception {
        return authed(delete("/clubs/" + club + "/roles/" + role), login);
    }

    private ResultActions joinSettings(TestTokens.Login login, String club, String policy, String role)
            throws Exception {
        return authed(put("/clubs/" + club + "/join-settings").contentType(MediaType.APPLICATION_JSON)
                .content(ClubApiTest.json(Map.of("joinPolicy", policy, "defaultJoinRoleId", role))), login);
    }

    private ResultActions assign(TestTokens.Login login, String club, List<TestTokens.Login> targets, String role)
            throws Exception {
        List<String> ids = targets.stream().map(t -> t.userPublicId().toString()).toList();
        return authed(put("/clubs/" + club + "/members/roles").contentType(MediaType.APPLICATION_JSON)
                .content(ClubApiTest.json(Map.of("userIds", ids, "roleId", role))), login);
    }

    private ResultActions transfer(TestTokens.Login login, String club, TestTokens.Login target,
            String previousRole) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("userId", target.userPublicId().toString());
        if (previousRole != null) {
            body.put("previousOwnerRoleId", previousRole);
        }
        return authed(post("/clubs/" + club + "/owner-transfer").contentType(MediaType.APPLICATION_JSON)
                .content(ClubApiTest.json(body)), login);
    }

    private void joinAs(String club, TestTokens.Login login, String roleName) {
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                SELECT c.id, ?, 'ACTIVE', r.id, now() FROM clubs c JOIN club_roles r ON r.club_id = c.id
                WHERE c.public_id = ?::uuid AND r.name = ?
                """, userId(login), club, roleName);
    }

    private String roleId(String club, String name) {
        return jdbc.queryForObject("""
                SELECT r.public_id::text FROM club_roles r JOIN clubs c ON c.id = r.club_id
                WHERE c.public_id = ?::uuid AND r.name = ?""", String.class, club, name);
    }

    private String roleName(String club, TestTokens.Login login) {
        return jdbc.queryForObject("""
                SELECT r.name FROM club_memberships m JOIN club_roles r ON r.id = m.role_id
                WHERE m.club_id = ? AND m.user_id = ?""", String.class, clubId(club), userId(login));
    }

    private List<String> permissions(String role) {
        return jdbc.queryForList("""
                SELECT p.permission FROM club_role_permissions p JOIN club_roles r ON r.id = p.role_id
                WHERE r.public_id = ?::uuid ORDER BY p.permission""", String.class, role);
    }

    private long count(String fromWhere) {
        return jdbc.queryForObject("SELECT count(*) FROM " + fromWhere, Long.class);
    }

    private long clubId(String club) {
        return jdbc.queryForObject("SELECT id FROM clubs WHERE public_id = ?::uuid", Long.class, club);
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
