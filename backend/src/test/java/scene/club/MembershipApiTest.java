package scene.club;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 가입 신청 · 취소 · 승인 · 거절 · 나가기 · 강퇴 · 내 동아리 · 알림 저장. 진짜 토큰 · 필터 체인 · DB */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class, TestTokens.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class MembershipApiTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TestTokens testTokens;

    @Autowired
    MutableClock clock;

    @Autowired
    NotificationWriter notifications;

    @Autowired
    TransactionTemplate tx;

    // ── 신청 ──

    @Test
    void 승인_필요_동아리에_신청하면_대기가_되고_활동_중인_운영진과_소유자만_알림을_받는다() throws Exception {
        TestTokens.Login owner = login();
        String club = recruitingClub(owner);
        TestTokens.Login manager = login();
        TestTokens.Login member = login();
        TestTokens.Login suspendedManager = login();
        joinAs(club, manager, ClubCreationService.MANAGER_ROLE);
        joinAs(club, member, ClubCreationService.MEMBER_ROLE);
        joinAs(club, suspendedManager, ClubCreationService.MANAGER_ROLE);
        jdbc.update("UPDATE users SET status = 'SUSPENDED' WHERE id = ?", userId(suspendedManager));
        TestTokens.Login applicant = login();

        apply(club, applicant, Map.of("realName", "홍길동", "nickname", "23기길동"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"));

        assertThat(membership(club, applicant)).containsEntry("status", "PENDING")
                .containsEntry("nickname", "23기길동");
        assertThat(jdbc.queryForObject("SELECT real_name FROM users WHERE id = ?", String.class, userId(applicant)))
                .isEqualTo("홍길동");
        assertThat(actions(club, applicant)).containsExactly("APPLIED");
        assertThat(jdbc.queryForList("""
                        SELECT user_id FROM notifications WHERE type = 'CLUB_APPLIED' AND actor_user_id = ?
                        """, Long.class, userId(applicant)))
                .containsExactlyInAnyOrder(userId(owner), userId(manager));
    }

    @Test
    void 같은_순간에_두_명이_신청해도_운영진_알림은_둘이고_같은_알림을_다시_쓰면_하나다() throws Exception {
        TestTokens.Login owner = login();
        String club = recruitingClub(owner);
        apply(club, loginWithRealName(), Map.of()).andExpect(status().isCreated());
        apply(club, loginWithRealName(), Map.of()).andExpect(status().isCreated());
        assertThat(count("notifications WHERE user_id = " + userId(owner))).isEqualTo(2);

        long clubId = clubId(club);
        Runnable again = () -> notifications.write(List.of(userId(owner)), NotificationType.CLUB_APPLIED,
                NotificationTarget.club(clubId), 1L, null, Instant.EPOCH);
        tx.executeWithoutResult(s -> {
            again.run();
            again.run();
        });
        assertThat(count("notifications WHERE user_id = " + userId(owner))).isEqualTo(3);

        // 트랜잭션이 되돌려지면 알림도 남지 않는다
        tx.executeWithoutResult(s -> {
            notifications.write(List.of(userId(owner)), NotificationType.CLUB_APPLIED,
                    NotificationTarget.club(clubId), 2L, null, Instant.EPOCH);
            s.setRollbackOnly();
        });
        assertThat(count("notifications WHERE user_id = " + userId(owner))).isEqualTo(3);
    }

    @Test
    void 실명이_없으면_400_모집_안하면_409_정지_회원은_403_지운_동아리는_404() throws Exception {
        TestTokens.Login owner = login();
        String club = recruitingClub(owner);
        TestTokens.Login noName = login();

        expectProblem(apply(club, noName, Map.of()), 400, "REAL_NAME_REQUIRED");
        expectProblem(apply(club, noName, Map.of("realName", "홍1")), 400, "VALIDATION_FAILED");
        assertThat(count("club_memberships")).isEqualTo(1);

        jdbc.update("UPDATE clubs SET recruiting = false WHERE public_id = ?::uuid", club);
        expectProblem(apply(club, loginWithRealName(), Map.of()), 409, "CLUB_NOT_RECRUITING");

        TestTokens.Login suspended = testTokens.login(UserStatus.SUSPENDED, ClientType.APP);
        expectProblem(apply(club, suspended, Map.of()), 403, "ACCOUNT_SUSPENDED");
        expectProblem(apply(UUID.randomUUID().toString(), loginWithRealName(), Map.of()), 404, "CLUB_NOT_FOUND");
        mockMvc.perform(post("/clubs/" + club + "/applications").contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isUnauthorized());
    }

    @Test
    void 바로_가입이면_바로_부원이_되지만_강퇴된_적이_있으면_대기() throws Exception {
        TestTokens.Login owner = login();
        String club = recruitingClub(owner);
        jdbc.update("UPDATE clubs SET join_policy = 'AUTO' WHERE public_id = ?::uuid", club);
        TestTokens.Login applicant = loginWithRealName();

        apply(club, applicant, Map.of()).andExpect(jsonPath("$.status").value("ACTIVE"));
        assertThat(roleName(club, applicant)).isEqualTo(ClubCreationService.MEMBER_ROLE);
        assertThat(actions(club, applicant)).containsExactly("AUTO_JOINED");
        assertThat(count("notifications")).isZero();

        kick(owner, club, applicant).andExpect(status().isNoContent());
        apply(club, applicant, Map.of()).andExpect(jsonPath("$.status").value("PENDING"));
        assertThat(count("notifications WHERE type = 'CLUB_APPLIED'")).isEqualTo(1);
    }

    @Test
    void 이미_부원이거나_대기면_409_30일_지난_대기는_만료_기록_뒤_새_신청() throws Exception {
        TestTokens.Login owner = login();
        String club = recruitingClub(owner);
        expectProblem(apply(club, owner, Map.of()), 409, "MEMBERSHIP_EXISTS");

        TestTokens.Login applicant = loginWithRealName();
        apply(club, applicant, Map.of()).andExpect(status().isCreated());
        expectProblem(apply(club, applicant, Map.of()), 409, "MEMBERSHIP_EXISTS");

        clock.advance(Duration.ofDays(30).plusSeconds(1));
        applicant = again(applicant);
        apply(club, applicant, Map.of()).andExpect(status().isCreated());
        assertThat(actions(club, applicant)).containsExactly("APPLIED", "EXPIRED", "APPLIED");
        assertThat(membership(club, applicant)).containsEntry("status", "PENDING");
    }

    @Test
    void 나갔다_다시_가입하면_동아리_닉네임은_남고_역할은_가입_기본_역할() throws Exception {
        TestTokens.Login owner = login();
        String club = recruitingClub(owner);
        TestTokens.Login applicant = loginWithRealName();
        apply(club, applicant, Map.of("nickname", "옛닉", "bio", "옛소개")).andExpect(status().isCreated());
        approve(owner, club, applicant).andExpect(status().isNoContent());
        jdbc.update("""
                UPDATE club_memberships SET role_id = (SELECT id FROM club_roles WHERE club_id = club_memberships.club_id
                AND name = ?) WHERE user_id = ?""", ClubCreationService.VIEWER_ROLE, userId(applicant));

        leave(applicant, club).andExpect(status().isNoContent());
        apply(club, applicant, Map.of()).andExpect(status().isCreated());
        approve(owner, club, applicant).andExpect(status().isNoContent());

        assertThat(membership(club, applicant)).containsEntry("nickname", "옛닉").containsEntry("bio", "옛소개");
        assertThat(roleName(club, applicant)).isEqualTo(ClubCreationService.MEMBER_ROLE);
    }

    // ── 취소 · 목록 ──

    @Test
    void 신청을_취소하면_끝나고_대기가_없으면_아무것도_안_한다() throws Exception {
        TestTokens.Login owner = login();
        String club = recruitingClub(owner);
        TestTokens.Login applicant = loginWithRealName();
        apply(club, applicant, Map.of()).andExpect(status().isCreated());

        cancel(applicant, club).andExpect(status().isNoContent());
        assertThat(membership(club, applicant)).containsEntry("status", "INACTIVE")
                .containsEntry("end_reason", "CANCELED");
        cancel(applicant, club).andExpect(status().isNoContent());
        cancel(owner, club).andExpect(status().isNoContent());
        assertThat(actions(club, applicant)).containsExactly("APPLIED", "CANCELED");
        assertThat(membership(club, owner)).containsEntry("status", "ACTIVE");
    }

    @Test
    void 신청_목록은_실명과_이전_강퇴를_보이고_만료_정지_신청은_빠진다() throws Exception {
        TestTokens.Login owner = login();
        String club = recruitingClub(owner);
        TestTokens.Login old = loginWithRealName();
        apply(club, old, Map.of()).andExpect(status().isCreated());
        clock.advance(Duration.ofDays(20));
        owner = again(owner);
        TestTokens.Login kicked = loginWithRealName();
        joinAs(club, kicked, ClubCreationService.MEMBER_ROLE);
        kick(owner, club, kicked).andExpect(status().isNoContent());
        apply(club, kicked, Map.of("nickname", "동아리닉")).andExpect(status().isCreated());
        TestTokens.Login suspended = loginWithRealName();
        apply(club, suspended, Map.of()).andExpect(status().isCreated());
        jdbc.update("UPDATE users SET status = 'SUSPENDED' WHERE id = ?", userId(suspended));

        authed(get("/clubs/" + club + "/applications"), owner)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].userId").value(old.userPublicId().toString()))
                .andExpect(jsonPath("$.items[0].realName").value("홍길동"))
                .andExpect(jsonPath("$.items[0].previouslyKicked").value(false))
                .andExpect(jsonPath("$.items[1].nickname").value("동아리닉"))
                .andExpect(jsonPath("$.items[1].previouslyKicked").value(true));

        clock.advance(Duration.ofDays(11));
        owner = again(owner);
        authed(get("/clubs/" + club + "/applications"), owner)
                .andExpect(jsonPath("$.items.length()").value(1));

        TestTokens.Login member = login();
        joinAs(club, member, ClubCreationService.MEMBER_ROLE);
        expectProblem(authed(get("/clubs/" + club + "/applications"), member), 403, "FORBIDDEN");
    }

    @Test
    void 가입_이유는_운영진의_신청_목록에만_보이고_처리되거나_다시_신청하면_지워진다() throws Exception {
        TestTokens.Login owner = login();
        String club = recruitingClub(owner);
        TestTokens.Login applicant = loginWithRealName();
        String applications = "/clubs/" + club + "/applications";
        apply(club, applicant, Map.of("reason", "  락킹을 꾸준히 하고 싶어요 ")).andExpect(status().isCreated());
        authed(get(applications), owner).andExpect(jsonPath("$.items[0].reason").value("락킹을 꾸준히 하고 싶어요"));
        assertThat(membership(club, applicant)).containsEntry("consent_version", MembershipService.OLD_CONSENT_VERSION);

        cancel(applicant, club).andExpect(status().isNoContent());
        assertThat(membership(club, applicant)).containsEntry("apply_reason", null);
        apply(club, applicant, Map.of()).andExpect(status().isCreated());
        authed(get(applications), owner).andExpect(jsonPath("$.items[0].reason").doesNotExist());
        cancel(applicant, club).andExpect(status().isNoContent());

        apply(club, applicant, Map.of("reason", "다시")).andExpect(status().isCreated());
        approve(owner, club, applicant).andExpect(status().isNoContent());
        assertThat(membership(club, applicant)).containsEntry("status", "ACTIVE").containsEntry("apply_reason", null);
    }

    @Test
    void 동의하지_않거나_가입_이유가_100자를_넘으면_400() throws Exception {
        String club = recruitingClub(login());
        TestTokens.Login applicant = loginWithRealName();
        expectProblem(apply(club, applicant, Map.of("agreed", false)), 400, "VALIDATION_FAILED");
        expectProblem(authed(post("/clubs/" + club + "/applications").contentType(MediaType.APPLICATION_JSON)
                .content("{}"), applicant), 400, "VALIDATION_FAILED");
        expectProblem(apply(club, applicant, Map.of("reason", "가".repeat(101))), 400, "VALIDATION_FAILED");
        apply(club, applicant, Map.of("reason", "가".repeat(100))).andExpect(status().isCreated());
    }

    // ── 승인 · 거절 ──

    @Test
    void 승인하면_가입_기본_역할과_알림_거절하면_사유가_이력에_남는다() throws Exception {
        TestTokens.Login owner = login();
        String club = recruitingClub(owner);
        TestTokens.Login yes = loginWithRealName();
        TestTokens.Login no = loginWithRealName();
        apply(club, yes, Map.of()).andExpect(status().isCreated());
        apply(club, no, Map.of()).andExpect(status().isCreated());

        approve(owner, club, yes).andExpect(status().isNoContent());
        assertThat(roleName(club, yes)).isEqualTo(ClubCreationService.MEMBER_ROLE);
        assertThat(actions(club, yes)).containsExactly("APPLIED", "APPROVED");
        assertThat(count("notifications WHERE type = 'CLUB_APPROVED' AND user_id = " + userId(yes))).isEqualTo(1);
        expectProblem(approve(owner, club, yes), 404, "APPLICATION_NOT_FOUND");

        authed(post("/clubs/" + club + "/applications/" + no.userPublicId() + "/reject")
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"  부원이 아닙니다 \"}"), owner)
                .andExpect(status().isNoContent());
        assertThat(membership(club, no)).containsEntry("end_reason", "REJECTED");
        assertThat(jdbc.queryForObject("SELECT reason FROM membership_history WHERE action = 'REJECTED'",
                String.class)).isEqualTo("부원이 아닙니다");
        assertThat(count("notifications WHERE type = 'CLUB_REJECTED' AND user_id = " + userId(no))).isEqualTo(1);

        // 사유 없이 본문 없이도 된다
        TestTokens.Login third = loginWithRealName();
        apply(club, third, Map.of()).andExpect(status().isCreated());
        authed(post("/clubs/" + club + "/applications/" + third.userPublicId() + "/reject"), owner)
                .andExpect(status().isNoContent());
    }

    @Test
    void 만료된_신청과_다른_동아리_신청은_승인할_수_없다() throws Exception {
        TestTokens.Login owner = login();
        String club = recruitingClub(owner);
        String other = recruitingClub(login());
        TestTokens.Login elsewhere = loginWithRealName();
        apply(other, elsewhere, Map.of()).andExpect(status().isCreated());
        expectProblem(approve(owner, club, elsewhere), 404, "APPLICATION_NOT_FOUND");
        expectProblem(authed(post("/clubs/" + club + "/applications/" + UUID.randomUUID() + "/approve"), owner),
                404, "APPLICATION_NOT_FOUND");

        TestTokens.Login late = loginWithRealName();
        apply(club, late, Map.of()).andExpect(status().isCreated());
        clock.advance(Duration.ofDays(31));
        expectProblem(approve(again(owner), club, late), 404, "APPLICATION_NOT_FOUND");
    }

    // ── 나가기 · 강퇴 ──

    @Test
    void 나가면_동아리_권한을_잃고_소유자는_나갈_수도_강퇴될_수도_없다() throws Exception {
        TestTokens.Login owner = login();
        String club = recruitingClub(owner);
        TestTokens.Login manager = login();
        joinAs(club, manager, ClubCreationService.MANAGER_ROLE);

        leave(manager, club).andExpect(status().isNoContent());
        assertThat(membership(club, manager)).containsEntry("status", "INACTIVE").containsEntry("end_reason", "LEFT")
                .containsEntry("role_id", null);
        assertThat(jdbc.queryForObject("SELECT from_role_name FROM membership_history WHERE action = 'LEFT'",
                String.class)).isEqualTo(ClubCreationService.MANAGER_ROLE);
        expectProblem(authed(get("/clubs/" + club + "/applications"), manager), 403, "FORBIDDEN");
        expectProblem(leave(manager, club), 403, "FORBIDDEN");

        expectProblem(leave(owner, club), 409, "OWNER_PROTECTED");
        TestTokens.Login another = login();
        joinAs(club, another, ClubCreationService.MANAGER_ROLE);
        expectProblem(kick(another, club, owner), 409, "OWNER_PROTECTED");
        assertThat(membership(club, owner)).containsEntry("status", "ACTIVE");
    }

    @Test
    void 강퇴는_본인이_안_되고_내_권한보다_넓은_역할도_안_된다() throws Exception {
        TestTokens.Login owner = login();
        String club = recruitingClub(owner);
        // 부원 관리만 가진 역할
        jdbc.update("""
                INSERT INTO club_roles (club_id, name) SELECT id, '부원관리' FROM clubs WHERE public_id = ?::uuid
                """, club);
        jdbc.update("""
                INSERT INTO club_role_permissions (role_id, permission)
                SELECT id, 'MEMBER_MANAGE' FROM club_roles WHERE name = '부원관리'
                """);
        TestTokens.Login keeper = login();
        TestTokens.Login manager = login();
        TestTokens.Login viewer = login();
        joinAs(club, keeper, "부원관리");
        joinAs(club, manager, ClubCreationService.MANAGER_ROLE);
        joinAs(club, viewer, ClubCreationService.VIEWER_ROLE);

        expectProblem(kick(keeper, club, keeper), 400, "VALIDATION_FAILED");
        expectProblem(kick(keeper, club, manager), 403, "FORBIDDEN");
        expectProblem(kick(keeper, club, UUIDLogin.of(UUID.randomUUID())), 404, "MEMBER_NOT_FOUND");
        kick(keeper, club, viewer).andExpect(status().isNoContent());
        expectProblem(kick(keeper, club, viewer), 404, "MEMBER_NOT_FOUND");
        assertThat(membership(club, viewer)).containsEntry("end_reason", "KICKED");
        assertThat(membership(club, viewer).get("kicked_at")).isNotNull();

        // 운영진은 모든 권한이라 부원관리 역할을, 소유자는 누구든
        kick(manager, club, keeper).andExpect(status().isNoContent());
        kick(owner, club, manager).andExpect(status().isNoContent());
        assertThat(actions(club, manager)).containsExactly("KICKED");
    }

    // ── 내 동아리 ──

    @Test
    void 내_동아리는_활동과_30일_안_대기만_보이고_지운_동아리는_빠진다() throws Exception {
        TestTokens.Login me = loginWithRealName();
        String mine = recruitingClub(me);
        String joined = recruitingClub(login());
        String waiting = recruitingClub(login());
        String expired = recruitingClub(login());
        String left = recruitingClub(login());
        String gone = recruitingClub(login());
        apply(expired, me, Map.of()).andExpect(status().isCreated());
        clock.advance(Duration.ofDays(31));
        me = again(me);
        joinAs(joined, me, ClubCreationService.MEMBER_ROLE);
        joinAs(left, me, ClubCreationService.MEMBER_ROLE);
        leave(me, left).andExpect(status().isNoContent());
        joinAs(gone, me, ClubCreationService.MEMBER_ROLE);
        jdbc.update("UPDATE clubs SET deleted_at = now(), owner_user_id = NULL, owner_status = NULL "
                + "WHERE public_id = ?::uuid", gone);
        apply(waiting, me, Map.of()).andExpect(status().isCreated());
        jdbc.update("UPDATE club_memberships SET nickname = '우리끼리' WHERE club_id = (SELECT id FROM clubs WHERE public_id = ?::uuid) AND user_id = (SELECT id FROM users WHERE public_id = ?)",
                joined, me.userPublicId());
        String global = jdbc.queryForObject("SELECT nickname FROM users WHERE public_id = ?", String.class, me.userPublicId());

        authed(get("/me/clubs"), me)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].clubId").value(org.hamcrest.Matchers.contains(joined, mine, waiting)))
                .andExpect(jsonPath("$.items[0].role.name").value(ClubCreationService.MEMBER_ROLE))
                .andExpect(jsonPath("$.items[0].owner").value(false))
                .andExpect(jsonPath("$.items[0].appliedAt").isEmpty())
                .andExpect(jsonPath("$.items[0].nickname").value("우리끼리"))
                .andExpect(jsonPath("$.items[1].nickname").value(global))
                .andExpect(jsonPath("$.items[1].owner").value(true))
                .andExpect(jsonPath("$.items[2].status").value("PENDING"))
                .andExpect(jsonPath("$.items[2].role").isEmpty())
                .andExpect(jsonPath("$.items[2].appliedAt").isString());
    }

    @Test
    void 내_동아리의_가입_시각은_활동일_때만_온다() throws Exception {
        TestTokens.Login me = loginWithRealName();
        String first = recruitingClub(login());
        String second = recruitingClub(login());
        String again = recruitingClub(login());
        joinAs(first, me, ClubCreationService.MEMBER_ROLE);
        joinAs(second, me, ClubCreationService.MEMBER_ROLE);
        joinAs(again, me, ClubCreationService.MEMBER_ROLE);
        jdbc.update("UPDATE club_memberships SET joined_at = '2026-01-02T03:04:05Z' WHERE club_id = (SELECT id FROM clubs WHERE public_id = ?::uuid) AND user_id = (SELECT id FROM users WHERE public_id = ?)",
                first, me.userPublicId());
        leave(me, again).andExpect(status().isNoContent());
        apply(again, me, Map.of()).andExpect(status().isCreated());
        // 다시 신청한 대기에는 전에 가입한 때가 표에 남아 있다
        assertThat(membership(again, me)).containsEntry("status", "PENDING");
        assertThat(membership(again, me).get("joined_at")).isNotNull();

        String mine = "$.items[?(@.clubId == '%s')].joinedAt";
        authed(get("/me/clubs"), me)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath(mine.formatted(first)).value("2026-01-02T03:04:05Z"))
                .andExpect(jsonPath(mine.formatted(second)).value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.isA(String.class))))
                .andExpect(jsonPath(mine.formatted(second)).isNotEmpty())
                .andExpect(jsonPath("$.items[2].clubId").value(again))
                .andExpect(jsonPath("$.items[2].joinedAt").isEmpty());
    }

    // ── 도우미 ──

    /** 강퇴 대상으로 공개 ID만 쓰는 경우 */
    private record UUIDLogin(UUID id) {
        static TestTokens.Login of(UUID id) {
            return new TestTokens.Login(id, UUID.randomUUID(), "", "");
        }
    }

    private TestTokens.Login login() {
        return testTokens.login(UserStatus.ACTIVE, ClientType.APP);
    }

    /** 시계를 넘긴 뒤 같은 회원의 새 토큰 */
    private TestTokens.Login again(TestTokens.Login login) {
        return testTokens.again(login, ClientType.APP);
    }

    private TestTokens.Login loginWithRealName() {
        TestTokens.Login login = login();
        jdbc.update("UPDATE users SET real_name = '홍길동' WHERE public_id = ?", login.userPublicId());
        return login;
    }

    private String recruitingClub(TestTokens.Login owner) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("type", "CREW", "name", "크루" + UUID.randomUUID()
                .toString().substring(0, 6), "region", "SEOUL", "recruiting", true));
        String location = authed(post("/clubs").contentType(MediaType.APPLICATION_JSON)
                .content(ClubApiTest.json(body)), owner)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        return location.substring("/clubs/".length());
    }

    private ResultActions apply(String club, TestTokens.Login login, Map<String, Object> body) throws Exception {
        Map<String, Object> agreed = new HashMap<>(Map.of("agreed", true));
        agreed.putAll(body);
        return authed(post("/clubs/" + club + "/applications").contentType(MediaType.APPLICATION_JSON)
                .content(ClubApiTest.json(agreed)), login);
    }

    private ResultActions cancel(TestTokens.Login login, String club) throws Exception {
        return authed(delete("/clubs/" + club + "/applications/me"), login);
    }

    private ResultActions approve(TestTokens.Login manager, String club, TestTokens.Login applicant) throws Exception {
        return authed(post("/clubs/" + club + "/applications/" + applicant.userPublicId() + "/approve"), manager);
    }

    private ResultActions leave(TestTokens.Login login, String club) throws Exception {
        return authed(delete("/clubs/" + club + "/members/me"), login);
    }

    private ResultActions kick(TestTokens.Login manager, String club, TestTokens.Login target) throws Exception {
        return authed(delete("/clubs/" + club + "/members/" + target.userPublicId()), manager);
    }

    private void joinAs(String club, TestTokens.Login login, String roleName) {
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                SELECT c.id, ?, 'ACTIVE', r.id, now() FROM clubs c JOIN club_roles r ON r.club_id = c.id
                WHERE c.public_id = ?::uuid AND r.name = ?
                """, userId(login), club, roleName);
    }

    private Map<String, Object> membership(String club, TestTokens.Login login) {
        return jdbc.queryForMap("SELECT * FROM club_memberships WHERE club_id = ? AND user_id = ?",
                clubId(club), userId(login));
    }

    private String roleName(String club, TestTokens.Login login) {
        return jdbc.queryForObject("""
                SELECT r.name FROM club_memberships m JOIN club_roles r ON r.id = m.role_id
                WHERE m.club_id = ? AND m.user_id = ?""", String.class, clubId(club), userId(login));
    }

    private List<String> actions(String club, TestTokens.Login login) {
        return jdbc.queryForList("SELECT action FROM membership_history WHERE club_id = ? AND user_id = ? ORDER BY id",
                String.class, clubId(club), userId(login));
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
