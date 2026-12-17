package scene.event;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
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

/** 두 서비스 관리자가 같은 검수를 동시에. 실제 HTTP · 실제 트랜잭션 (event.md 3절) */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class ConcurrentReviewTest {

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
    void 두_관리자가_동시에_승인_반려하면_먼저_한_것만_반영되고_다른_쪽엔_처리자가_간다() throws Exception {
        TestTokens.Login one = admin();
        TestTokens.Login two = admin();
        TestTokens.Login author = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        String body = "{\"event\":{\"kind\":\"JAM\",\"title\":\"잼\",\"startsAt\":\"" + EventApiTest.at(1, 19)
                + "\",\"endsAt\":\"" + EventApiTest.at(1, 22) + "\",\"region\":\"SEOUL\",\"placeName\":\"연습실\","
                + "\"address\":\"서울\",\"paid\":false,\"applyMethod\":\"ONSITE\"}}";
        assertThat(http.send(request(author, "POST", "/events", body), HttpResponse.BodyHandlers.ofString())
                .statusCode()).isEqualTo(201);
        String page = http.send(request(one, "GET", "/admin/reviews?status=PENDING", ""),
                HttpResponse.BodyHandlers.ofString()).body();
        String reviewId = JsonPath.read(page, "$.items[0].reviewId");

        List<HttpResponse<String>> responses = race(
                request(one, "POST", "/admin/reviews/" + reviewId + "/approve", "{\"version\":1}"),
                request(two, "POST", "/admin/reviews/" + reviewId + "/reject", "{\"version\":1,\"reason\":\"중복\"}"));

        assertThat(responses).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(204, 409);
        HttpResponse<String> lost = responses.stream().filter(r -> r.statusCode() == 409).findFirst().orElseThrow();
        assertThat((String) JsonPath.read(lost.body(), "$.code")).isEqualTo("REVIEW_ALREADY_DONE");
        assertThat((String) JsonPath.read(lost.body(), "$.reviewer")).isNotEmpty();
        String status = jdbc.queryForObject("SELECT status FROM event_revisions", String.class);
        String eventStatus = jdbc.queryForObject("SELECT status FROM events", String.class);
        assertThat(eventStatus).isEqualTo(status.equals("APPROVED") ? "PUBLISHED" : "REJECTED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE type IN "
                + "('EVENT_APPROVED', 'EVENT_REJECTED')", Long.class)).isEqualTo(1);
    }

    private TestTokens.Login admin() {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        jdbc.update("INSERT INTO service_admins (user_id) SELECT id FROM users WHERE public_id = ?",
                login.userPublicId());
        return login;
    }

    private List<HttpResponse<String>> race(HttpRequest one, HttpRequest two) {
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<HttpResponse<String>>> sent = List.of(send(one, start), send(two, start));
        start.countDown();
        return sent.stream().map(CompletableFuture::join).toList();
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

    private HttpRequest request(TestTokens.Login login, String method, String path, String body) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + login.accessToken())
                .method(method, body.isEmpty() ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body))
                .build();
    }
}
