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

/** 같은 자리 · 같은 사람의 동시 신청. 실제 HTTP · 실제 트랜잭션 (event-apply.md 3절) */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class ConcurrentApplicationTest {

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
    void 정원_하나_남은_종류에_두_사람이_동시에_신청하면_하나만_되고_다른_종류는_계속_된다() throws Exception {
        TestTokens.Login admin = admin();
        String eventId = event(admin);
        String form = "{\"version\":%d,\"collectContact\":false,\"collectAffiliation\":false,\"questions\":[],"
                + "\"tickets\":[{\"name\":\"일반\",\"price\":0,\"capacity\":1},{\"name\":\"관객\",\"price\":0}]}";
        assertThat(send(admin, "PUT", "/events/" + eventId + "/application-form",
                form.formatted(version(admin, eventId))).statusCode()).isEqualTo(200);
        String page = send(admin, "GET", "/events/" + eventId + "/application-form", "").body();
        String general = JsonPath.read(page, "$.tickets[0].ticketId");
        String audience = JsonPath.read(page, "$.tickets[1].ticketId");

        List<HttpResponse<String>> responses = race(
                request(login(), "POST", "/events/" + eventId + "/applications", body(general)),
                request(login(), "POST", "/events/" + eventId + "/applications", body(general)));

        assertThat(responses).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(201, 409);
        HttpResponse<String> lost = responses.stream().filter(r -> r.statusCode() == 409).findFirst().orElseThrow();
        assertThat((String) JsonPath.read(lost.body(), "$.code")).isEqualTo("TICKET_FULL");
        assertThat(jdbc.queryForObject("SELECT applied_count FROM event_ticket_types WHERE position = 0",
                Integer.class)).isEqualTo(1);
        assertThat(send(login(), "POST", "/events/" + eventId + "/applications", body(audience)).statusCode())
                .isEqualTo(201);
    }

    @Test
    void 같은_사람이_동시에_두_번_신청하면_하나만() throws Exception {
        TestTokens.Login admin = admin();
        String eventId = event(admin);
        String form = "{\"version\":%d,\"collectContact\":false,\"collectAffiliation\":false,\"questions\":[],"
                + "\"tickets\":[{\"name\":\"일반\",\"price\":0}]}";
        send(admin, "PUT", "/events/" + eventId + "/application-form", form.formatted(version(admin, eventId)));
        String ticket = JsonPath.read(send(admin, "GET", "/events/" + eventId + "/application-form", "").body(),
                "$.tickets[0].ticketId");
        TestTokens.Login fan = login();

        List<HttpResponse<String>> responses = race(
                request(fan, "POST", "/events/" + eventId + "/applications", body(ticket)),
                request(fan, "POST", "/events/" + eventId + "/applications", body(ticket)));

        assertThat(responses).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(201, 409);
        HttpResponse<String> lost = responses.stream().filter(r -> r.statusCode() == 409).findFirst().orElseThrow();
        assertThat((String) JsonPath.read(lost.body(), "$.code")).isEqualTo("APPLICATION_EXISTS");
        assertThat(jdbc.queryForObject("SELECT applied_count FROM event_ticket_types", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_applications", Long.class)).isEqualTo(1);
    }

    private String event(TestTokens.Login admin) throws Exception {
        String body = "{\"event\":{\"kind\":\"JAM\",\"title\":\"잼\",\"startsAt\":\"" + EventApiTest.at(1, 19)
                + "\",\"endsAt\":\"" + EventApiTest.at(1, 22) + "\",\"region\":\"SEOUL\",\"placeName\":\"연습실\","
                + "\"address\":\"서울\",\"paid\":false,\"applyMethod\":\"IN_APP\"}}";
        HttpResponse<String> created = send(admin, "POST", "/events", body);
        assertThat(created.statusCode()).isEqualTo(201);
        return JsonPath.read(created.body(), "$.eventId");
    }

    private int version(TestTokens.Login login, String eventId) throws Exception {
        return JsonPath.read(send(login, "GET", "/events/" + eventId, "").body(), "$.manage.version");
    }

    private static String body(String ticketId) {
        return "{\"ticketId\":\"" + ticketId + "\",\"realName\":\"홍길동\",\"answers\":{},\"agreed\":true}";
    }

    private TestTokens.Login login() {
        return testTokens.login(UserStatus.ACTIVE, ClientType.APP);
    }

    private TestTokens.Login admin() {
        TestTokens.Login login = login();
        jdbc.update("INSERT INTO service_admins (user_id) SELECT id FROM users WHERE public_id = ?",
                login.userPublicId());
        return login;
    }

    private HttpResponse<String> send(TestTokens.Login login, String method, String path, String body)
            throws Exception {
        return http.send(request(login, method, path, body), HttpResponse.BodyHandlers.ofString());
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
