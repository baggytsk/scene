package scene.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/**
 * 같은 세션의 refresh가 동시에 와도 세션 행 잠금에서 한 줄로 선다. 서버 스레드가 따로 도는 실제 HTTP로 본다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, TestTokens.class})
@TruncateTables
class ConcurrentRefreshTest {

    @LocalServerPort
    int port;

    @Autowired
    TestTokens testTokens;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    private final HttpClient http = HttpClient.newHttpClient();
    private final ExecutorService executor = Executors.newFixedThreadPool(2);

    @AfterEach
    void stopThreads() throws InterruptedException {
        // 표 비우기(TRUNCATE)가 남은 잠금에 걸리지 않게 스레드를 먼저 끝낸다
        executor.shutdown();
        assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void 같은_토큰_두_요청이_동시에_와도_둘_다_200이고_현재_토큰은_둘_중_하나() throws Exception {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        CountDownLatch start = new CountDownLatch(1);

        List<CompletableFuture<HttpResponse<String>>> responses = List.of(
                CompletableFuture.supplyAsync(() -> refreshAfter(start, login.refreshToken()), executor),
                CompletableFuture.supplyAsync(() -> refreshAfter(start, login.refreshToken()), executor));
        start.countDown();

        List<HttpResponse<String>> done = responses.stream().map(CompletableFuture::join).toList();
        assertThat(done).extracting(HttpResponse::statusCode).containsExactly(200, 200);
        byte[] current = jdbc.queryForObject("SELECT refresh_hash FROM login_sessions WHERE public_id = ?",
                byte[].class, login.sessionPublicId());
        assertThat(done).extracting(response -> MessageDigest.isEqual(current, hashOf(refreshTokenOf(response))))
                .containsOnlyOnce(true);
    }

    @Test
    void 세션_행이_잠겨_있으면_refresh는_기다렸다가_끝난다() throws Exception {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        CompletableFuture<Void> holder = CompletableFuture.runAsync(() -> tx.executeWithoutResult(s -> {
            jdbc.queryForList("SELECT id FROM login_sessions WHERE public_id = ? FOR UPDATE",
                    login.sessionPublicId());
            locked.countDown();
            await(release);
        }), executor);
        locked.await(5, TimeUnit.SECONDS);

        CompletableFuture<HttpResponse<String>> refresh = http.sendAsync(request(login.refreshToken()),
                HttpResponse.BodyHandlers.ofString());
        assertThatThrownBy(() -> refresh.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);

        release.countDown();
        holder.get(5, TimeUnit.SECONDS);
        assertThat(refresh.get(5, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
    }

    private HttpResponse<String> refreshAfter(CountDownLatch start, String refreshToken) {
        await(start);
        try {
            return http.send(request(refreshToken), HttpResponse.BodyHandlers.ofString());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private HttpRequest request(String refreshToken) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/auth/refresh"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .build();
    }

    private static String refreshTokenOf(HttpResponse<String> response) {
        return JsonPath.read(response.body(), "$.refreshToken");
    }

    private static byte[] hashOf(String refreshToken) {
        String secret = refreshToken.substring(refreshToken.indexOf('.') + 1);
        return RefreshToken.hash(Base64.getUrlDecoder().decode(secret));
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
