package scene.board;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 게시판 쓰기를 다른 쓰기와 동시에. 실제 HTTP · 실제 트랜잭션 (board.md 3절 잠금 순서) */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class ConcurrentBoardTest {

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

    @Test
    void 고정_2개에서_두_공지를_동시에_고정하면_하나만_된다() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        TestTokens.Login manager = join(club, "운영진");
        for (int i = 0; i < 2; i++) {
            assertThat(http.send(request(owner, "POST", "/clubs/" + club + "/posts", notice(true)),
                    HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(201);
        }
        String a = postId(http.send(request(owner, "POST", "/clubs/" + club + "/posts", notice(false)),
                HttpResponse.BodyHandlers.ofString()));
        String b = postId(http.send(request(owner, "POST", "/clubs/" + club + "/posts", notice(false)),
                HttpResponse.BodyHandlers.ofString()));

        List<HttpResponse<String>> responses = race(
                request(owner, "PUT", "/clubs/" + club + "/posts/" + a + "/pin", ""),
                request(manager, "PUT", "/clubs/" + club + "/posts/" + b + "/pin", ""));

        assertThat(responses).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(204, 409);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM posts WHERE pinned_at IS NOT NULL", Long.class))
                .isEqualTo(3);
    }

    @Test
    void 강퇴와_그_사람의_공지_쓰기가_동시에_와도_멈추지_않고_나간_사람_이름으로_공지가_남지_않는다() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        TestTokens.Login manager = join(club, "운영진");
        join(club, "멤버");

        List<HttpResponse<String>> responses = race(
                request(manager, "POST", "/clubs/" + club + "/posts", notice(true)),
                request(owner, "DELETE", "/clubs/" + club + "/members/" + manager.userPublicId(), ""));

        assertThat(responses.get(1).statusCode()).isEqualTo(204);
        assertThat(responses.get(0).statusCode()).isIn(201, 403);
        long posts = jdbc.queryForObject("SELECT count(*) FROM posts", Long.class);
        // 공지가 먼저 들어갔으면 그때는 부원이었다. 강퇴가 먼저면 공지가 없다
        assertThat(posts).isEqualTo(responses.get(0).statusCode() == 201 ? 1 : 0);
    }

    private static String notice(boolean pinned) {
        return "{\"kind\":\"NOTICE\",\"title\":\"공지\",\"body\":\"본문\",\"pinned\":" + pinned + "}";
    }

    private static String postId(HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(201);
        return JsonPath.read(response.body(), "$.postId");
    }

    private List<HttpResponse<String>> race(HttpRequest one, HttpRequest two) {
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<HttpResponse<String>>> sent = List.of(send(one, start), send(two, start));
        start.countDown();
        return sent.stream().map(CompletableFuture::join).toList();
    }

    private TestTokens.Login login() {
        return testTokens.login(UserStatus.ACTIVE, ClientType.APP);
    }

    private String club(TestTokens.Login owner) throws Exception {
        HttpResponse<String> created = http.send(request(owner, "POST", "/clubs",
                "{\"type\":\"CREW\",\"name\":\"게시판크루" + UUID.randomUUID().toString().substring(0, 4)
                        + "\",\"region\":\"SEOUL\"}"), HttpResponse.BodyHandlers.ofString());
        assertThat(created.statusCode()).isEqualTo(201);
        return created.headers().firstValue("Location").orElseThrow().substring("/clubs/".length());
    }

    private TestTokens.Login join(String club, String roleName) {
        TestTokens.Login login = login();
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                SELECT c.id, u.id, 'ACTIVE', r.id, now() FROM clubs c JOIN club_roles r ON r.club_id = c.id
                JOIN users u ON u.public_id = ? WHERE c.public_id = ?::uuid AND r.name = ?
                """, login.userPublicId(), club, roleName);
        return login;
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
