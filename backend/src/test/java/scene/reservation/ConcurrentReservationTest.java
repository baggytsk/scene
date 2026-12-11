package scene.reservation;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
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

/** 같은 공간 · 같은 시간을 동시에 잡는다. 실제 HTTP · 실제 트랜잭션 (ADR-009) */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class ConcurrentReservationTest {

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
    void 바로_확정_공간의_같은_칸을_두_사람이_동시에_신청하면_하나만_확정된다() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        TestTokens.Login a = join(club, "멤버");
        TestTokens.Login b = join(club, "멤버");
        String room = resource(owner, club, "AUTO");

        List<HttpResponse<String>> responses = race(
                reserve(a, club, room, ReservationApiTest.at(1, 19), ReservationApiTest.at(1, 21)),
                reserve(b, club, room, ReservationApiTest.at(1, 20), ReservationApiTest.at(1, 22)));

        assertThat(responses).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(201, 409);
        assertThat(responses).filteredOn(r -> r.statusCode() == 409).singleElement()
                .satisfies(r -> assertThat(r.body()).contains("\"code\":\"RESERVATION_CONFLICT\""));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservations WHERE status = 'CONFIRMED'", Long.class))
                .isEqualTo(1);
    }

    @Test
    void 겹치는_대기_둘을_두_승인자가_동시에_승인하면_하나만_확정된다() throws Exception {
        TestTokens.Login owner = login();
        String club = club(owner);
        TestTokens.Login manager = join(club, "운영진");
        TestTokens.Login a = join(club, "멤버");
        TestTokens.Login b = join(club, "멤버");
        String room = resource(owner, club, "APPROVAL");
        String first = id(http.send(reserve(a, club, room, ReservationApiTest.at(1, 19), ReservationApiTest.at(1, 21)),
                HttpResponse.BodyHandlers.ofString()));
        String second = id(http.send(reserve(b, club, room, ReservationApiTest.at(1, 20), ReservationApiTest.at(1, 22)),
                HttpResponse.BodyHandlers.ofString()));

        List<HttpResponse<String>> responses = race(
                request(owner, "POST", "/clubs/" + club + "/reservations/" + first + "/approve", ""),
                request(manager, "POST", "/clubs/" + club + "/reservations/" + second + "/approve", ""));

        assertThat(responses).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(200, 409);
        assertThat(responses).filteredOn(r -> r.statusCode() == 409).singleElement()
                .satisfies(r -> assertThat(r.body()).contains("\"code\":\"RESERVATION_STATE_CHANGED\""));
        assertThat(jdbc.queryForList("SELECT status || ':' || coalesce(end_reason, '') FROM reservations",
                String.class)).containsExactlyInAnyOrder("CONFIRMED:", "REJECTED:OVERLAPPED");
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
                "{\"type\":\"CREW\",\"name\":\"예약크루" + UUID.randomUUID().toString().substring(0, 4)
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

    private String resource(TestTokens.Login owner, String club, String mode) throws Exception {
        HttpResponse<String> created = http.send(request(owner, "POST", "/clubs/" + club + "/resources",
                "{\"name\":\"연습실\",\"approvalMode\":\"" + mode + "\",\"bookingWindowDays\":14,"
                        + "\"returnRecordEnabled\":false}"), HttpResponse.BodyHandlers.ofString());
        assertThat(created.statusCode()).isEqualTo(201);
        return JsonPath.read(created.body(), "$.resourceId");
    }

    private HttpRequest reserve(TestTokens.Login login, String club, String room, Instant startsAt, Instant endsAt) {
        return request(login, "POST", "/clubs/" + club + "/reservations",
                "{\"resourceId\":\"" + room + "\",\"startsAt\":\"" + startsAt + "\",\"endsAt\":\"" + endsAt + "\"}");
    }

    private static String id(HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(201);
        return JsonPath.read(response.body(), "$.reservationId");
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
