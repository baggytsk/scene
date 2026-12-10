package scene.auth;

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
import scene.support.TruncateTables;
import scene.user.LoginProvider;

/** 가입 화면을 두 번 눌러 같은 요청이 동시에 오는 경우. 실제 HTTP · 실제 트랜잭션 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@TruncateTables
class ConcurrentSignupTest {

    @LocalServerPort
    int port;

    @Autowired
    SignupTokens signupTokens;

    @Autowired
    JdbcTemplate jdbc;

    private final HttpClient http = HttpClient.newHttpClient();
    private final ExecutorService executor = Executors.newFixedThreadPool(2);

    @AfterEach
    void stopThreads() throws InterruptedException {
        executor.shutdown();
        assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void 같은_가입을_동시에_두_번_보내면_하나만_가입되고_다른_하나는_ALREADY_SIGNED_UP() throws Exception {
        String token = signupTokens.issue(LoginProvider.KAKAO, "kakao-1").token();
        String body = SignupApiTest.json(token, "남진", null, null, SignupApiTest.currentTerms());
        CountDownLatch start = new CountDownLatch(1);

        List<CompletableFuture<HttpResponse<String>>> sent = List.of(send(body, start), send(body, start));
        start.countDown();
        List<HttpResponse<String>> responses = sent.stream().map(CompletableFuture::join).toList();

        assertThat(responses).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(201, 409);
        assertThat(responses).filteredOn(r -> r.statusCode() == 409)
                .singleElement().satisfies(r -> assertThat(r.body()).contains("\"code\":\"ALREADY_SIGNED_UP\""));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM login_sessions", Long.class)).isEqualTo(1);
    }

    private CompletableFuture<HttpResponse<String>> send(String body, CountDownLatch start) {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/auth/signup"))
                .header("Content-Type", "application/json")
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
