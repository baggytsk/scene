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
import org.junit.jupiter.api.Test;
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

/** 두 운영진이 같은 가입 신청을 동시에 승인한다. 실제 HTTP · 실제 트랜잭션 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, TestTokens.class})
@TruncateTables
class ConcurrentApprovalTest {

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
    void 같은_신청을_동시에_승인하면_하나만_되고_다른_하나는_APPLICATION_NOT_FOUND() throws Exception {
        TestTokens.Login owner = login();
        TestTokens.Login manager = login();
        TestTokens.Login applicant = login();
        jdbc.update("UPDATE users SET real_name = '홍길동' WHERE public_id = ?", applicant.userPublicId());

        HttpResponse<String> created = http.send(request(owner, "POST", "/clubs",
                "{\"type\":\"CREW\",\"name\":\"동시크루\",\"region\":\"SEOUL\",\"recruiting\":true}"),
                HttpResponse.BodyHandlers.ofString());
        assertThat(created.statusCode()).isEqualTo(201);
        String club = created.headers().firstValue("Location").orElseThrow().substring("/clubs/".length());
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                SELECT c.id, u.id, 'ACTIVE', r.id, now() FROM clubs c JOIN club_roles r ON r.club_id = c.id
                JOIN users u ON u.public_id = ? WHERE c.public_id = ?::uuid AND r.name = ?
                """, manager.userPublicId(), club, ClubCreationService.MANAGER_ROLE);
        assertThat(http.send(request(applicant, "POST", "/clubs/" + club + "/applications", "{\"agreed\":true}"),
                HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(201);

        String path = "/clubs/" + club + "/applications/" + applicant.userPublicId() + "/approve";
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<HttpResponse<String>>> sent = List.of(
                send(request(owner, "POST", path, ""), start), send(request(manager, "POST", path, ""), start));
        start.countDown();
        List<HttpResponse<String>> responses = sent.stream().map(CompletableFuture::join).toList();

        assertThat(responses).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(204, 404);
        assertThat(responses).filteredOn(r -> r.statusCode() == 404)
                .singleElement().satisfies(r -> assertThat(r.body()).contains("\"code\":\"APPLICATION_NOT_FOUND\""));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM membership_history WHERE action = 'APPROVED'",
                Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE type = 'CLUB_APPROVED'",
                Long.class)).isEqualTo(1);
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
