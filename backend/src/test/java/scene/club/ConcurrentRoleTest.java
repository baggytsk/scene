package scene.club;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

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
