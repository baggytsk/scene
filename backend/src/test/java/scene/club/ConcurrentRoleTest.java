package scene.club;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;
import scene.user.WithdrawalCompleted;

/** 동아리 행 잠금으로 겹치는 쓰기가 차례로 가는지. 실제 HTTP · 실제 트랜잭션, 어느 순서로 가도 500이 없다 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, TestTokens.class})
@TruncateTables
class ConcurrentRoleTest {

    @LocalServerPort
    int port;

    @Autowired
    TestTokens testTokens;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    ApplicationEventPublisher events;

    private final HttpClient http = HttpClient.newHttpClient();
    private final ExecutorService executor = Executors.newFixedThreadPool(2);

    @AfterEach
    void cleanUp() throws InterruptedException {
        executor.shutdown();
        assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
    }

    @RepeatedTest(3)
    void 역할_지우기와_그_역할로_지정이_겹쳐도_500이_없고_지운_역할을_가진_부원이_없다() throws Exception {
        TestTokens.Login owner = login();
        TestTokens.Login member = login();
        String club = club(owner);
        join(club, member, "멤버");
        String role = roleId(club, "뷰어");

        List<HttpResponse<String>> responses = race(
                request(owner, "DELETE", "/clubs/" + club + "/roles/" + role, ""),
                request(owner, "PUT", "/clubs/" + club + "/members/roles",
                        "{\"userIds\":[\"" + member.userPublicId() + "\"],\"roleId\":\"" + role + "\"}"));

        assertThat(responses.get(0).statusCode()).isEqualTo(204);
        assertThat(responses.get(1).statusCode()).isIn(200, 404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM club_roles WHERE public_id = ?::uuid", Long.class,
                role)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT r.name FROM club_memberships m JOIN club_roles r ON r.id = m.role_id
                JOIN users u ON u.id = m.user_id WHERE u.public_id = ?""", String.class, member.userPublicId()))
                .isEqualTo("멤버");
    }

    @RepeatedTest(3)
    void 넘기기와_받는_사람_나가기가_겹치면_하나만_된다() throws Exception {
        TestTokens.Login owner = login();
        TestTokens.Login next = login();
        String club = club(owner);
        join(club, next, "멤버");

        List<HttpResponse<String>> responses = race(
                request(owner, "POST", "/clubs/" + club + "/owner-transfer",
                        "{\"userId\":\"" + next.userPublicId() + "\"}"),
                request(next, "DELETE", "/clubs/" + club + "/members/me", ""));

        int transfer = responses.get(0).statusCode();
        int leave = responses.get(1).statusCode();
        assertThat(List.of(transfer, leave)).isIn(List.of(204, 409), List.of(404, 204));
        long ownerId = jdbc.queryForObject("SELECT owner_user_id FROM clubs WHERE public_id = ?::uuid", Long.class,
                club);
        assertThat(jdbc.queryForObject("SELECT status FROM club_memberships WHERE user_id = ? AND club_id = "
                + "(SELECT id FROM clubs WHERE public_id = ?::uuid)", String.class, ownerId, club))
                .isEqualTo("ACTIVE");
    }

    @RepeatedTest(3)
    void 두_사람이_동시에_매니저로_정해도_한_줄이다() throws Exception {
        TestTokens.Login owner = login();
        TestTokens.Login member = login();
        String club = club(owner);
        join(club, member, "멤버");
        List<HttpResponse<String>> responses = race(manager(owner, club, member, "가"), manager(owner, club, member, "나"));
        assertThat(responses).allSatisfy(r -> assertThat(r.statusCode()).isEqualTo(204));
        assertThat(managerRoles()).isEqualTo(1);
    }

    @RepeatedTest(3)
    void 매니저_정하기와_나가기_내보내기가_겹쳐도_매니저_역할이_남지_않는다() throws Exception {
        TestTokens.Login owner = login();
        TestTokens.Login leaver = login();
        TestTokens.Login kicked = login();
        String club = club(owner);
        join(club, leaver, "멤버");
        join(club, kicked, "멤버");

        List<HttpResponse<String>> leave = race(manager(owner, club, leaver, "담당"),
                request(leaver, "DELETE", "/clubs/" + club + "/members/me", ""));
        List<HttpResponse<String>> kick = race(manager(owner, club, kicked, "담당"),
                request(owner, "DELETE", "/clubs/" + club + "/members/" + kicked.userPublicId(), ""));

        for (List<HttpResponse<String>> responses : List.of(leave, kick)) {
            assertThat(responses.get(0).statusCode()).isIn(204, 404);
            assertThat(responses.get(1).statusCode()).isEqualTo(204);
        }
        assertThat(managerRoles()).isZero();
    }

    /** 탈퇴 완료는 동아리 행을 잡지 않아 소속 행에서 기다린다 */
    @RepeatedTest(3)
    void 매니저_정하기와_탈퇴_완료가_겹쳐도_매니저_역할이_남지_않는다() throws Exception {
        TestTokens.Login owner = login();
        TestTokens.Login member = login();
        String club = club(owner);
        join(club, member, "멤버");
        long user = jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, member.userPublicId());

        CountDownLatch start = new CountDownLatch(1);
        CompletableFuture<HttpResponse<String>> set = send(manager(owner, club, member, "담당"), start);
        CompletableFuture<Void> withdrawal = CompletableFuture.runAsync(() -> {
            start.countDown();
            tx.executeWithoutResult(s -> events.publishEvent(new WithdrawalCompleted(user, false, Instant.now())));
        }, executor);

        assertThat(set.join().statusCode()).isIn(204, 404);
        withdrawal.join();
        assertThat(managerRoles()).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM club_memberships WHERE user_id = ?", String.class, user))
                .isEqualTo("INACTIVE");
    }

    /** 메서드 보안의 검사는 트랜잭션 밖이다: 검사를 지난 뒤 동아리 행을 기다리는 사이 권한이 빠지면 막혀야 한다 */
    @Test
    void 검사를_지난_뒤_권한을_빼면_아무것도_바뀌지_않는다() throws Exception {
        TestTokens.Login owner = login();
        TestTokens.Login manager = login();
        TestTokens.Login member = login();
        TestTokens.Login applicant = login();
        String club = club(owner);
        for (TestTokens.Login login : List.of(manager, member, applicant)) {
            join(club, login, "멤버");
        }
        jdbc.update("""
                UPDATE club_memberships SET status = 'PENDING', role_id = NULL, joined_at = NULL, applied_at = now()
                WHERE user_id = (SELECT id FROM users WHERE public_id = ?)""", applicant.userPublicId());
        String path = "/clubs/" + club;
        String who = "/members/" + member.userPublicId();
        String application = path + "/applications/" + applicant.userPublicId();
        String item = "{\"name\":\"스피커\",\"approvalMode\":\"AUTO\"}";
        assertThat(http.send(request(owner, "POST", path + "/items", item), HttpResponse.BodyHandlers.ofString())
                .statusCode()).isEqualTo(201);
        String itemPath = path + "/items/" + jdbc.queryForObject("SELECT public_id::text FROM resources", String.class);
        String viewer = roleId(club, "뷰어");

        for (HttpRequest request : List.of(
                manager(manager, club, member, "담당"),
                request(manager, "PUT", path + "/members/roles",
                        "{\"userIds\":[\"" + member.userPublicId() + "\"],\"roleId\":\"" + viewer + "\"}"),
                request(manager, "POST", path + "/roles", "{\"name\":\"새 역할\",\"permissions\":[]}"),
                request(manager, "PUT", path + "/roles/" + viewer, "{\"name\":\"구경\",\"permissions\":[]}"),
                request(manager, "DELETE", path + "/roles/" + viewer, ""),
                request(manager, "PUT", path + "/join-settings",
                        "{\"joinPolicy\":\"AUTO\",\"defaultJoinRoleId\":\"" + viewer + "\"}"),
                request(manager, "DELETE", path + who, ""),
                request(manager, "POST", application + "/approve", ""),
                request(manager, "POST", application + "/reject", "{}"),
                request(manager, "POST", path + "/items", item.replace("스피커", "조명")),
                request(manager, "PUT", itemPath, item.replace("스피커", "조명")),
                request(manager, "DELETE", itemPath, ""))) {
            // 멤버의 권한은 남겨 둔다: 권한의 범위가 아니라 '부원 · 역할 관리'나 '물품 관리' 자체를 다시 보는지
            assertThat(http.send(request(owner, "PUT", path + "/members/" + manager.userPublicId() + "/manager", """
                    {"name":"담당","permissions":["POST_WRITE","RESERVATION_CREATE","ITEM_MANAGE","MEMBER_MANAGE"]}"""),
                    HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(204);
            boolean items = request.uri().getPath().contains("/items");
            HttpResponse<String> response = whileLocked(club, request, () -> jdbc.update("""
                    DELETE FROM club_role_permissions WHERE permission = ?
                    AND role_id = (SELECT role_id FROM club_memberships m JOIN users u ON u.id = m.user_id
                                   WHERE u.public_id = ?)""", items ? "ITEM_MANAGE" : "MEMBER_MANAGE",
                    manager.userPublicId()));
            assertThat(response.statusCode()).as(request.method() + " " + request.uri().getPath()).isEqualTo(403);
        }
    }

    /** 탈퇴 신청도 동아리 행부터 잡아 넘기기와 차례로 간다 */
    @RepeatedTest(3)
    void 넘기기와_받는_사람의_탈퇴_신청이_겹쳐도_탈퇴_대기_소유자가_없다() throws Exception {
        TestTokens.Login owner = login();
        TestTokens.Login next = login();
        String club = club(owner);
        join(club, next, "멤버");

        List<HttpResponse<String>> responses = race(
                request(owner, "POST", "/clubs/" + club + "/owner-transfer",
                        "{\"userId\":\"" + next.userPublicId() + "\"}"),
                request(next, "POST", "/me/withdrawal", "{\"deletePosts\":false}"));

        assertThat(List.of(responses.get(0).statusCode(), responses.get(1).statusCode()))
                .isIn(List.of(204, 409), List.of(404, 200));
        assertThat(jdbc.queryForObject("SELECT u.status FROM clubs c JOIN users u ON u.id = c.owner_user_id",
                String.class)).isEqualTo("ACTIVE");
    }

    /** 동아리 행을 잡아 두고 요청을 보낸 뒤, 요청이 그 행을 기다리면 {@code change}를 하고 놓는다 */
    private HttpResponse<String> whileLocked(String club, HttpRequest request, Runnable change) {
        CompletableFuture<HttpResponse<String>> sent = tx.execute(s -> {
            jdbc.queryForObject("SELECT id FROM clubs WHERE public_id = ?::uuid FOR UPDATE", Long.class, club);
            CompletableFuture<HttpResponse<String>> waiting = send(request, new CountDownLatch(0));
            Instant until = Instant.now().plusSeconds(5);
            while (jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' "
                    + "AND datname = current_database()", Long.class) == 0) {
                assertThat(waiting.isDone() || Instant.now().isAfter(until)).as("동아리 행을 기다리지 않음: "
                        + request.method() + " " + request.uri().getPath()).isFalse();
                jdbc.queryForList("SELECT pg_sleep(0.01)");
            }
            change.run();
            return waiting;
        });
        return sent.join();
    }

    private HttpRequest manager(TestTokens.Login by, String club, TestTokens.Login target, String name) {
        return request(by, "PUT", "/clubs/" + club + "/members/" + target.userPublicId() + "/manager",
                "{\"name\":\"" + name + "\",\"permissions\":[\"ITEM_MANAGE\"]}");
    }

    private long managerRoles() {
        return jdbc.queryForObject("SELECT count(*) FROM club_roles WHERE member_user_id IS NOT NULL", Long.class);
    }

    private List<HttpResponse<String>> race(HttpRequest first, HttpRequest second) {
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<HttpResponse<String>>> sent = List.of(send(first, start), send(second, start));
        start.countDown();
        return sent.stream().map(CompletableFuture::join).toList();
    }

    private String club(TestTokens.Login owner) throws Exception {
        HttpResponse<String> created = http.send(request(owner, "POST", "/clubs",
                "{\"type\":\"CREW\",\"name\":\"동시크루\",\"region\":\"SEOUL\"}"), HttpResponse.BodyHandlers.ofString());
        assertThat(created.statusCode()).isEqualTo(201);
        return created.headers().firstValue("Location").orElseThrow().substring("/clubs/".length());
    }

    private void join(String club, TestTokens.Login login, String roleName) {
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                SELECT c.id, u.id, 'ACTIVE', r.id, now() FROM clubs c JOIN club_roles r ON r.club_id = c.id
                JOIN users u ON u.public_id = ? WHERE c.public_id = ?::uuid AND r.name = ?
                """, login.userPublicId(), club, roleName);
    }

    private String roleId(String club, String name) {
        return jdbc.queryForObject("""
                SELECT r.public_id::text FROM club_roles r JOIN clubs c ON c.id = r.club_id
                WHERE c.public_id = ?::uuid AND r.name = ?""", String.class, club, name);
    }

    private TestTokens.Login login() {
        return testTokens.login(UserStatus.ACTIVE, ClientType.APP);
    }

    private HttpRequest request(TestTokens.Login login, String method, String path, String body) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + login.accessToken())
                .method(method, body.isEmpty() ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body))
                .build();
    }

    private CompletableFuture<HttpResponse<String>> send(HttpRequest request, CountDownLatch start) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                start.await();
                return http.send(request, HttpResponse.BodyHandlers.ofString());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }, executor);
    }
}
