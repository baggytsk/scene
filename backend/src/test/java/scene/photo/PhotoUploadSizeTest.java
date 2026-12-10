package scene.photo;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/**
 * 크기 한도는 진짜 Tomcat이 본문을 읽을 때 걸리므로 실제 HTTP로 본다 (MockMvc의 multipart는 한도를 보지 않는다).
 * 10~11MB는 multipart 한도 → 처리기, 11MB 넘는 길이는 필터가 본문 전에 413.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, TestTokens.class, InMemoryPhotoStorage.class})
@TruncateTables
class PhotoUploadSizeTest {

    private static final String BOUNDARY = "scene-test-boundary";

    @LocalServerPort
    int port;

    @Autowired
    TestTokens testTokens;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void 파일이_10MB를_넘으면_413_PHOTO_TOO_LARGE() throws Exception {
        HttpResponse<String> response = upload(10 * 1024 * 1024 + 500 * 1024);

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.body()).contains("\"code\":\"PHOTO_TOO_LARGE\"");
    }

    @Test
    void 요청이_11MB를_넘으면_본문_전에_413_PHOTO_TOO_LARGE() throws Exception {
        HttpResponse<String> response = upload(11 * 1024 * 1024 + 300 * 1024);

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.body()).contains("\"code\":\"PHOTO_TOO_LARGE\"");
    }

    private HttpResponse<String> upload(int fileBytes) throws Exception {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"purpose\"\r\n\r\nUSER_PROFILE\r\n"
                + "--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.jpg\"\r\n"
                + "Content-Type: image/jpeg\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        body.writeBytes(new byte[fileBytes]);
        body.writeBytes(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.US_ASCII));
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/photos"))
                .header("Authorization", "Bearer " + login.accessToken())
                .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
