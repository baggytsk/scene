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

/** 매니저 · 운영진 역할 · 함께 쓰는 역할의 운영 권한 · 나뉜 권한을 모르는 옛 앱 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class})
@TruncateTables
class ClubManagerApiTest {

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
    OwnerSuccession succession;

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

    // ── 매니저 ──

    @Test
    void 매니저는_사람마다_이름과_권한이_다르고_목록에는_권한자에게만_권한이_보인다() throws Exception {
        TestTokens.Login other = join("멤버");
        manager(owner, member, "예약 담당", "RESERVATION_APPROVE", "POST_WRITE").andExpect(status().isNoContent());
        manager(owner, other, "예약 담당", "ITEM_MANAGE").andExpect(status().isNoContent());

        authed(get(path("")), member)
                .andExpect(jsonPath("$.myMembership.role.name").value("예약 담당"))
                .andExpect(jsonPath("$.myMembership.role.manager").value(true))
                .andExpect(jsonPath("$.myMembership.role.staff").value(false))
                .andExpect(jsonPath("$.myMembership.permissions.length()").value(2));
        String mine = "$.items[?(@.userId=='" + member.userPublicId() + "')]";
        authed(get(path("/members")), owner)
                .andExpect(jsonPath(mine + ".managerPermissions[1]").value("RESERVATION_APPROVE"))
                .andExpect(jsonPath("$.items[0].role.staff").value(true))
                .andExpect(jsonPath("$.items[0].managerPermissions").doesNotExist());
        authed(get(path("/members")), member)
                .andExpect(jsonPath(mine + ".role.manager").value(true))
                .andExpect(jsonPath("$.items[1].managerPermissions").doesNotExist());
        // 함께 쓰는 역할 목록에는 없다
        authed(get(path("/roles")), owner).andExpect(jsonPath("$.items.length()").value(3));

        // 고치기: 같은 역할 줄, 이름만 바꿔도 기록
        String before = roleIdOf(member);
        manager(owner, member, "총무", "RESERVATION_APPROVE", "POST_WRITE").andExpect(status().isNoContent());
        manager(owner, member, "총무", "RESERVATION_APPROVE", "POST_WRITE").andExpect(status().isNoContent());
        assertThat(roleIdOf(member)).isEqualTo(before);
        authed(get(path("/history/roles")), owner)
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].action").value("UPDATED"))
                .andExpect(jsonPath("$.items[0].before.name").value("예약 담당"))
                .andExpect(jsonPath("$.items[0].member.userId").value(member.userPublicId().toString()));
        assertThat(changes(member)).containsExactly("멤버>예약 담당");
    }

    @Test
    void 운영_권한이_없거나_소유자로_보이는_이름은_400이고_부회장은_된다() throws Exception {
        expect(manager(owner, member, "그냥", "POST_WRITE", "RESERVATION_CREATE"), 400, "VALIDATION_FAILED");
        expect(manager(owner, member, "그냥"), 400, "VALIDATION_FAILED");
        for (String name : List.of("운영진", "운 영 진", " 회장 ", "소유자", "운\u200B영진", "", "가".repeat(21), "씨발")) {
            expect(manager(owner, member, name, "NOTICE_MANAGE"), 400, "VALIDATION_FAILED");
        }
        assertThat(managers()).isZero();
        manager(owner, member, "부회장", "NOTICE_MANAGE").andExpect(status().isNoContent());
    }

    @Test
    void 매니저를_고칠_때_나뉜_권한을_아는_앱은_보낸_그대로이고_모르는_앱은_짝을_맞춘다() throws Exception {
        managerWith(owner, member, 2, "살림", "RESOURCE_MANAGE", "NOTICE_MANAGE").andExpect(status().isNoContent());
        assertThat(permissions(roleIdOf(member))).containsExactlyInAnyOrder("RESOURCE_MANAGE", "NOTICE_MANAGE");

        managerWith(owner, member, 2, "살림", "RESOURCE_MANAGE", "ITEM_MANAGE").andExpect(status().isNoContent());
        assertThat(permissions(roleIdOf(member))).containsExactlyInAnyOrder("RESOURCE_MANAGE", "ITEM_MANAGE");

        // 표시가 없으면 역할과 같이: 그대로 둔 부모의 짝은 지금 값, 새로 켠 부모의 짝은 함께
        managerWith(owner, member, null, "살림", "RESOURCE_MANAGE", "NOTICE_MANAGE").andExpect(status().isNoContent());
        assertThat(permissions(roleIdOf(member))).containsExactlyInAnyOrder("RESOURCE_MANAGE", "ITEM_MANAGE",
                "NOTICE_MANAGE", "POST_MANAGE");
        expect(managerWith(owner, member, 3, "살림", "RESOURCE_MANAGE"), 400, "VALIDATION_FAILED");
    }

    @Test
    void 내게_없는_권한_나보다_큰_사람_나_자신_소유자는_매니저로_정할_수_없다() throws Exception {
        TestTokens.Login chief = join("멤버");
        manager(owner, chief, "부원 담당", "MEMBER_MANAGE", "POST_WRITE", "RESERVATION_CREATE")
                .andExpect(status().isNoContent());
        TestTokens.Login bigger = join("멤버");
        manager(owner, bigger, "물품 담당", "ITEM_MANAGE").andExpect(status().isNoContent());

        expect(manager(chief, member, "물품", "ITEM_MANAGE"), 403, "FORBIDDEN");
        expect(manager(chief, bigger, "이름만", "ITEM_MANAGE"), 403, "FORBIDDEN");
        expect(manager(chief, bigger, "줄이기", "MEMBER_MANAGE"), 403, "FORBIDDEN");
        expect(manager(chief, chief, "나", "MEMBER_MANAGE"), 400, "VALIDATION_FAILED");
        expect(manager(chief, owner, "소유", "MEMBER_MANAGE"), 409, "OWNER_PROTECTED");
        expect(manager(member, bigger, "멤버가", "ITEM_MANAGE"), 403, "FORBIDDEN");
        manager(chief, member, "부원 부담당", "MEMBER_MANAGE").andExpect(status().isNoContent());

        // 부원이 아닌 사람 · 대기 신청자 · 나간 사람
        TestTokens.Login applicant = login();
        jdbc.update("INSERT INTO club_memberships (club_id, user_id, status, applied_at) VALUES (?, ?, 'PENDING', now())",
                clubId(), userId(applicant));
        TestTokens.Login left = join("멤버");
        authed(delete(path("/members/me")), left).andExpect(status().isNoContent());
        for (TestTokens.Login wrong : List.of(login(), applicant, left)) {
            expect(manager(owner, wrong, "담당", "ITEM_MANAGE"), 404, "MEMBER_NOT_FOUND");
        }
        // 내보내기도 같은 규칙
        expect(authed(delete(path("/members/" + bigger.userPublicId())), chief), 403, "FORBIDDEN");
    }

    @Test
    void 매니저_역할의_번호로는_아무것도_할_수_없다() throws Exception {
        manager(owner, member, "담당", "ITEM_MANAGE").andExpect(status().isNoContent());
        String role = roleIdOf(member);
        TestTokens.Login other = join("멤버");
        expect(updateRole(owner, role, "x", List.of(), true), 404, "ROLE_NOT_FOUND");
        expect(authed(delete(path("/roles/" + role)), owner), 404, "ROLE_NOT_FOUND");
        expect(assign(owner, other, role), 404, "ROLE_NOT_FOUND");
        expect(joinSettings(owner, role), 404, "ROLE_NOT_FOUND");
        expect(transfer(other, role), 404, "ROLE_NOT_FOUND");
    }

    @Test
    void 다른_역할을_받거나_나가거나_내보내지면_매니저_역할이_지워지고_이력에_이름이_남는다() throws Exception {
        manager(owner, member, "담당", "ITEM_MANAGE").andExpect(status().isNoContent());
        assign(owner, member, sharedRole("멤버")).andExpect(status().isOk());
        assertThat(managers()).isZero();
        assertThat(changes(member)).containsExactly("멤버>담당", "담당>멤버");

        TestTokens.Login leaver = join("멤버");
        TestTokens.Login kicked = join("멤버");
        manager(owner, leaver, "나갈 담당", "ITEM_MANAGE").andExpect(status().isNoContent());
        manager(owner, kicked, "내보낼 담당", "ITEM_MANAGE").andExpect(status().isNoContent());
        authed(delete(path("/members/me")), leaver).andExpect(status().isNoContent());
        authed(delete(path("/members/" + kicked.userPublicId())), owner).andExpect(status().isNoContent());
        assertThat(managers()).isZero();
        assertThat(jdbc.queryForList("SELECT from_role_name FROM membership_history WHERE action IN ('LEFT', 'KICKED') "
                + "ORDER BY id", String.class)).containsExactly("나갈 담당", "내보낼 담당");
    }

    // ── 소유자가 된 매니저 ──

    @Test
    void 소유자를_넘겨받은_매니저는_매니저가_끝나고_다시_넘기면_부원_권한만_남는다() throws Exception {
        manager(owner, member, "담당", "CLUB_MANAGE", "MEMBER_MANAGE").andExpect(status().isNoContent());
        transfer(member, null).andExpect(status().isNoContent());
        assertThat(managers()).isZero();
        assertThat(changes(member)).containsExactly("멤버>담당", "담당>멤버");
        assertThat(changes(owner)).isEmpty();

        TestTokens.Login first = owner;
        owner = member;
        transfer(first, null).andExpect(status().isNoContent());
        authed(get(path("")), member)
                .andExpect(jsonPath("$.myMembership.owner").value(false))
                .andExpect(jsonPath("$.myMembership.permissions.length()").value(2));
    }

    @Test
    void 서비스_관리자가_바꾸거나_소유자의_탈퇴로_넘어가도_매니저가_끝난다() throws Exception {
        manager(owner, member, "담당", "CLUB_MANAGE").andExpect(status().isNoContent());
        TestTokens.Login admin = login();
        jdbc.update("INSERT INTO service_admins (user_id) VALUES (?)", userId(admin));
        authed(post("/admin/clubs/" + club + "/owner-recovery").contentType(MediaType.APPLICATION_JSON)
                .content(ClubApiTest.json(Map.of("newOwnerId", member.userPublicId().toString(), "currentOwnerId",
                        owner.userPublicId().toString(), "reason", "연락 끊김"))), admin).andExpect(status().isNoContent());
        assertThat(managers()).isZero();
        assertThat(roleName(member)).isEqualTo("멤버");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM membership_history WHERE action = 'ROLE_CHANGED' "
                + "AND actor_user_id IS NULL AND from_role_name = '담당'", Long.class)).isEqualTo(1);

        TestTokens.Login next = join("멤버");
        long now = userId(member);
        owner = member;
        manager(owner, next, "다음", "CLUB_MANAGE").andExpect(status().isNoContent());
        jdbc.update("UPDATE club_memberships SET role_id = (SELECT id FROM club_roles WHERE name = '멤버' LIMIT 1) "
                + "WHERE role_id = (SELECT id FROM club_roles WHERE staff)");
        tx.executeWithoutResult(s -> succession.handOver(succession.lockOwned(now), now, Instant.now()));
        assertThat(jdbc.queryForObject("SELECT owner_user_id FROM clubs", Long.class)).isEqualTo(userId(next));
        assertThat(managers()).isZero();
        assertThat(roleName(next)).isEqualTo("멤버");
    }

    // ── 함께 쓰는 역할 (규칙 F) · 운영진 ──

    /** 옛 서버로 되돌린 동안 다른 역할을 받은 매니저: 쓰지 않는 매니저 역할이 남아 있다 */
    @Test
    void 쓰지_않는_매니저_역할이_남은_사람이_소유자가_되면_역할만_지우고_옮긴_기록은_없다() throws Exception {
        manager(owner, member, "담당", "ITEM_MANAGE").andExpect(status().isNoContent());
        jdbc.update("UPDATE club_memberships SET role_id = (SELECT id FROM club_roles WHERE public_id = ?::uuid) "
                + "WHERE user_id = ?", sharedRole("뷰어"), userId(member));
        List<String> before = changes(member);
        transfer(member, null).andExpect(status().isNoContent());
        assertThat(managers()).isZero();
        assertThat(roleName(member)).isEqualTo("뷰어");
        assertThat(changes(member)).isEqualTo(before);
    }

    @Test
    void 여러_동아리의_매니저가_탈퇴를_마치면_매니저_역할이_모두_지워진다() throws Exception {
        long user = userId(member);
        manager(owner, member, "담당", "ITEM_MANAGE").andExpect(status().isNoContent());
        for (int i = 0; i < 2; i++) {
            TestTokens.Login other = login();
            club = createClub(other);
            jdbc.update("""
                    INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                    SELECT id, ?, 'ACTIVE', default_join_role_id, now() FROM clubs WHERE public_id = ?::uuid""", user, club);
            manager(other, member, "담당", "ITEM_MANAGE").andExpect(status().isNoContent());
        }
        assertThat(managers()).isEqualTo(3);

        tx.executeWithoutResult(s -> events.publishEvent(new WithdrawalCompleted(user, false, Instant.now())));

        assertThat(managers()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM club_memberships WHERE user_id = ? AND status = 'ACTIVE'",
                Long.class, user)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM club_role_history WHERE member_user_id IS NOT NULL",
                Long.class)).isZero();
    }

    @Test
    void 함께_쓰는_역할에는_운영_권한을_새로_넣을_수_없고_있던_것은_두거나_뺄_수만_있다() throws Exception {
        for (Integer version : new Integer[] {null, 2}) {
            expect(createRole(owner, "역할" + version, List.of("POST_WRITE", "NOTICE_MANAGE"), version), 409,
                    "OPERATION_PERMISSION_NOT_ALLOWED");
        }
        createRole(owner, "신입", List.of("POST_WRITE"), 2).andExpect(status().isCreated())
                .andExpect(jsonPath("$.staff").value(false));
        expect(updateRole(owner, sharedRole("신입"), "신입", List.of("ITEM_MANAGE"), true), 409,
                "OPERATION_PERMISSION_NOT_ALLOWED");

        // 규칙이 생기기 전에 만든 역할
        String old = legacyRole("RESERVATION_APPROVE", "ITEM_MANAGE");
        updateRole(owner, old, "옛 담당", List.of("RESERVATION_APPROVE", "ITEM_MANAGE", "POST_WRITE"), true)
                .andExpect(status().isOk());
        updateRole(owner, old, "옛 담당", List.of("RESERVATION_APPROVE"), true).andExpect(status().isOk());
        expect(updateRole(owner, old, "옛 담당", List.of("RESERVATION_APPROVE", "ITEM_MANAGE"), true), 409,
                "OPERATION_PERMISSION_NOT_ALLOWED");
    }

    @Test
    void 운영진은_이름과_권한을_바꾸고_뺀_권한도_다시_넣지만_지우거나_기본_역할로_고를_수_없다() throws Exception {
        String staff = sharedRole("운영진");
        updateRole(owner, staff, "임원진", List.of(), true).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("임원진")).andExpect(jsonPath("$.staff").value(true));
        // 권한을 모두 뺐어도 기본 역할이 될 수 없다
        expect(joinSettings(owner, staff), 409, "STAFF_ROLE_NOT_FOR_JOIN");
        expect(authed(delete(path("/roles/" + staff)), owner), 409, "STAFF_ROLE_REQUIRED");
        updateRole(owner, staff, "임원진", ALL, true).andExpect(status().isOk())
                .andExpect(jsonPath("$.permissions.length()").value(9));
        // 비운 이름은 보통 역할이 쓸 수 있고, 표시로 구분된다
        createRole(owner, "운영진", List.of(), 2).andExpect(status().isCreated())
                .andExpect(jsonPath("$.staff").value(false));

        // 운영진인 사람은 자기 역할을 못 고치고, 권한이 모자란 매니저도 못 고친다
        TestTokens.Login insider = join("임원진");
        expect(updateRole(insider, staff, "x", ALL, true), 403, "FORBIDDEN");
        manager(owner, member, "부원 담당", "MEMBER_MANAGE").andExpect(status().isNoContent());
        expect(updateRole(member, staff, "x", ALL, true), 403, "FORBIDDEN");
        manager(owner, member, "부회장", ALL.toArray(String[]::new)).andExpect(status().isNoContent());
        updateRole(member, staff, "집행부", ALL, true).andExpect(status().isOk());
        // 소유자가 아니면 권한부터 본다: 권한이 다 있으면 409, 자기 역할이거나 모자라면 403
        expect(authed(delete(path("/roles/" + staff)), member), 409, "STAFF_ROLE_REQUIRED");
        expect(joinSettings(member, staff), 409, "STAFF_ROLE_NOT_FOR_JOIN");
        expect(authed(delete(path("/roles/" + staff)), insider), 403, "FORBIDDEN");
    }

    @Test
    void 운영진_역할이_있어도_혼자_남은_동아리는_지울_수_있다() throws Exception {
        authed(delete(path("/members/me")), member).andExpect(status().isNoContent());
        authed(delete(path("")), owner).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM club_roles WHERE staff", Long.class)).isEqualTo(1);
    }

    // ── 나뉜 권한을 모르는 옛 앱 ──

    @Test
    void 옛_앱이_부모를_켜고_끄면_짝도_함께_바뀌고_그대로_두면_짝도_그대로다() throws Exception {
        String staff = sharedRole("운영진");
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
        String staff = sharedRole("운영진");
        updateRole(owner, staff, "운영진", List.of(), true).andExpect(status().isOk());
        manager(owner, member, "공간 담당", "MEMBER_MANAGE", "RESOURCE_MANAGE").andExpect(status().isNoContent());
        expect(updateRole(member, staff, "운영진", List.of("RESOURCE_MANAGE"), false), 403, "FORBIDDEN");
        updateRole(member, staff, "운영진", List.of("RESOURCE_MANAGE"), true).andExpect(status().isOk());
    }

    // ── 더 새 서버가 넣은, 이 서버가 모르는 권한 ──

    @Test
    void 모르는_권한이_있어도_화면이_열리고_역할을_고쳐도_그_행이_남는다() throws Exception {
        String staff = sharedRole("운영진");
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

    private ResultActions manager(TestTokens.Login by, TestTokens.Login target, String name, String... permissions)
            throws Exception {
        return managerWith(by, target, 2, name, permissions);
    }

    private ResultActions managerWith(TestTokens.Login by, TestTokens.Login target, Integer version, String name,
            String... permissions) throws Exception {
        return authed(put(path("/members/" + target.userPublicId() + "/manager")).contentType(MediaType.APPLICATION_JSON)
                .content(roleJson(name, List.of(permissions), version)), by);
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

    private ResultActions transfer(TestTokens.Login target, String previousRole) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("userId", target.userPublicId().toString()));
        if (previousRole != null) {
            body.put("previousOwnerRoleId", previousRole);
        }
        return authed(post(path("/owner-transfer")).contentType(MediaType.APPLICATION_JSON)
                .content(ClubApiTest.json(body)), owner);
    }

    private String createClub(TestTokens.Login by) throws Exception {
        String location = authed(post("/clubs").contentType(MediaType.APPLICATION_JSON).content("""
                {"type":"CREW","name":"매니저크루","region":"SEOUL"}"""), by)
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        return location.substring("/clubs/".length());
    }

    private TestTokens.Login join(String role) {
        TestTokens.Login login = login();
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                SELECT r.club_id, ?, 'ACTIVE', r.id, now() FROM club_roles r WHERE r.public_id = ?::uuid""", userId(login),
                sharedRole(role));
        return login;
    }

    private String legacyRole(String... permissions) {
        String role = jdbc.queryForObject("INSERT INTO club_roles (club_id, name) VALUES (?, '옛 담당') RETURNING public_id::text",
                String.class, clubId());
        for (String permission : permissions) {
            jdbc.update("INSERT INTO club_role_permissions (role_id, permission) SELECT id, ? FROM club_roles "
                    + "WHERE public_id = ?::uuid", permission, role);
        }
        return role;
    }

    private String sharedRole(String name) {
        return jdbc.queryForObject("SELECT public_id::text FROM club_roles WHERE name = ? AND member_user_id IS NULL",
                String.class, name);
    }

    private String roleIdOf(TestTokens.Login login) {
        return jdbc.queryForObject("SELECT r.public_id::text FROM club_roles r WHERE r.member_user_id = ?", String.class,
                userId(login));
    }

    private String roleName(TestTokens.Login login) {
        return jdbc.queryForObject("SELECT r.name FROM club_memberships m JOIN club_roles r ON r.id = m.role_id "
                + "WHERE m.user_id = ?", String.class, userId(login));
    }

    private List<String> permissions(String role) {
        return jdbc.queryForList("SELECT p.permission FROM club_role_permissions p JOIN club_roles r ON r.id = p.role_id "
                + "WHERE r.public_id = ?::uuid", String.class, role);
    }

    private List<String> changes(TestTokens.Login login) {
        return jdbc.queryForList("SELECT from_role_name || '>' || to_role_name FROM membership_history "
                + "WHERE user_id = ? AND action = 'ROLE_CHANGED' ORDER BY id", String.class, userId(login));
    }

    private long managers() {
        return jdbc.queryForObject("SELECT count(*) FROM club_roles WHERE member_user_id IS NOT NULL", Long.class);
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
