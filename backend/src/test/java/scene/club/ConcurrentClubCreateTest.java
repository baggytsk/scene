package scene.club;

import static org.assertj.core.api.Assertions.assertThat;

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

/** 두 사람이 같은 학교에 같은 이름 동아리를 동시에 만든다. 실제 HTTP · 실제 트랜잭션 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, TestTokens.class})
@TruncateTables
class ConcurrentClubCreateTest {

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
        ClubTestSchools.delete(jdbc);
    }

    @Test
    void 같은_학교에_같은_이름을_동시에_만들면_하나만_되고_다른_하나는_CLUB_NAME_TAKEN() {
        UUID school = ClubTestSchools.create(jdbc, "T-동시학교");
        String body = ClubApiTest.json(ClubApiTest.clubIn(school, "Hype"));
        CountDownLatch start = new CountDownLatch(1);

        List<CompletableFuture<HttpResponse<String>>> sent = List.of(
                send(testTokens.login(UserStatus.ACTIVE, ClientType.APP), body, start),
                send(testTokens.login(UserStatus.ACTIVE, ClientType.APP), body, start));
        start.countDown();
        List<HttpResponse<String>> responses = sent.stream().map(CompletableFuture::join).toList();

        assertThat(responses).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(201, 409);
        assertThat(responses).filteredOn(r -> r.statusCode() == 409)
                .singleElement().satisfies(r -> assertThat(r.body()).contains("\"code\":\"CLUB_NAME_TAKEN\""));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM clubs", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM club_roles", Long.class)).isEqualTo(3);
    }

    private CompletableFuture<HttpResponse<String>> send(TestTokens.Login login, String body, CountDownLatch start) {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/clubs"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + login.accessToken())
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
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
