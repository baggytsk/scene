package scene.event;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import tools.jackson.databind.JsonNode;

/**
 * 구글 시트 · 드라이브 REST API. 서비스 계정 하나로 행사 시트 파일과 포스터 폴더만 연다 (그 둘만 공유받았다).
 * 실패해도 다시 하지 않는다: 어느 단계든 사람이 다시 눌러도 안전하다. 로그에 주소 · 내용을 남기지 않는다.
 */
@Component
@EnableConfigurationProperties(GoogleProperties.class)
class GoogleClient {

    static final long MAX_FILE_BYTES = 10L * 1024 * 1024;
    private static final String SCOPES =
            "https://www.googleapis.com/auth/spreadsheets https://www.googleapis.com/auth/drive.readonly";
    private static final Duration TOKEN_LIFETIME = Duration.ofHours(1);
    private static final Duration TOKEN_MARGIN = Duration.ofMinutes(5);
    private static final Logger log = LoggerFactory.getLogger(GoogleClient.class);

    private final GoogleProperties properties;
    private final @Nullable PrivateKey key;
    private final Clock clock;
    private final RestClient rest;
    private final String tokenUrl;
    private final String sheetsUrl;
    private final String driveUrl;
    private @Nullable Token token;

    private record Token(String value, Instant expiresAt) {
    }

    /** 폴더 안의 파일 하나 */
    record DriveFile(String id, String name, String md5, long size, Instant modifiedAt) {
    }

    GoogleClient(GoogleProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(20));
        this.rest = RestClient.builder().requestFactory(factory).build();
        String base = properties.baseUrl();
        boolean google = base == null || base.isBlank();
        this.tokenUrl = (google ? "https://oauth2.googleapis.com" : base) + "/token";
        this.sheetsUrl = (google ? "https://sheets.googleapis.com" : base) + "/v4/spreadsheets/{sheet}";
        this.driveUrl = (google ? "https://www.googleapis.com" : base) + "/drive/v3/files";
        List<String> missing = properties.missing();
        this.key = missing.isEmpty() ? privateKey(properties.privateKey()) : null;
        // 배포 직후에 알 수 있게 한 줄. 값은 남기지 않는다
        log.info("행사 시트 연결: {}", key != null ? "켜짐"
                : missing.isEmpty() ? "꺼짐 (SCENE_GOOGLE_PRIVATE_KEY의 모양이 틀림)" : "꺼짐 (빠진 설정: " + String.join(", ", missing) + ")");
    }

    /** 시트에서 {@code ranges}만, {@code cellFields} 칸 값만 읽는다. {@code sheets[0]}을 돌려준다 */
    JsonNode readSheet(List<String> ranges, String cellFields) {
        String fields = "sheets(properties(sheetId),data(startRow,startColumn,rowData(values(" + cellFields + "))))";
        StringBuilder url = new StringBuilder(sheetsUrl).append("?fields={fields}");
        List<Object> values = new ArrayList<>(List.of(sheetId(), fields));
        for (String range : ranges) {
            url.append("&ranges={r").append(values.size()).append('}');
            values.add(range);
        }
        JsonNode sheets = call(bearer -> rest.get().uri(url.toString(), values.toArray())
                .headers(h -> h.setBearerAuth(bearer)).retrieve().body(JsonNode.class)).path("sheets");
        if (sheets.isEmpty()) {
            throw new SceneException(ErrorCode.EVENT_SHEET_LAYOUT);
        }
        return sheets.get(0);
    }

    /** 시트의 탭 이름들 */
    List<String> tabs() {
        List<String> names = new ArrayList<>();
        for (JsonNode sheet : call(bearer -> rest.get().uri(sheetsUrl + "?fields={fields}", sheetId(), "sheets(properties(title))")
                .headers(h -> h.setBearerAuth(bearer)).retrieve().body(JsonNode.class)).path("sheets")) {
            names.add(sheet.path("properties").path("title").asString(""));
        }
        return names;
    }

    /** 요청 하나로 고친다: 구글은 모두 적거나 하나도 적지 않는다 */
    void updateSheet(List<Map<String, Object>> requests) {
        call(bearer -> rest.post().uri(sheetsUrl + ":batchUpdate", sheetId()).headers(h -> h.setBearerAuth(bearer))
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("requests", requests)).retrieve()
                .body(JsonNode.class));
    }

    /** 포스터 폴더 바로 아래의 파일 (구글 문서처럼 원본 파일이 없는 것은 빼고) */
    List<DriveFile> posterFiles() {
        List<DriveFile> files = new ArrayList<>();
        String page = "";
        do {
            String from = page;
            JsonNode body = call(bearer -> rest.get()
                    .uri(driveUrl + "?q={q}&pageSize=1000&fields={fields}" + (from.isEmpty() ? "" : "&pageToken={page}"),
                            "'" + folderId() + "' in parents and trashed = false",
                            "nextPageToken,files(id,name,md5Checksum,size,modifiedTime)", from)
                    .headers(h -> h.setBearerAuth(bearer)).retrieve().body(JsonNode.class));
            for (JsonNode file : body.path("files")) {
                if (file.hasNonNull("md5Checksum")) {
                    files.add(file(file));
                }
            }
            page = body.path("nextPageToken").asString("");
        } while (!page.isEmpty());
        return files;
    }

    /** 포스터 폴더 안의 파일 하나와 내용 */
    record Download(DriveFile file, byte[] content) {
    }

    /** 그 폴더의 파일이 아니면 404, 10MB를 넘으면 413 */
    Download poster(String fileId) {
        JsonNode body;
        try {
            body = call(bearer -> rest.get().uri(driveUrl + "/{id}?fields={fields}", fileId,
                            "id,name,md5Checksum,size,modifiedTime,parents,trashed")
                    .headers(h -> h.setBearerAuth(bearer)).retrieve().body(JsonNode.class));
        } catch (SceneException e) {
            throw e.errorCode() == ErrorCode.EVENT_SHEET_NO_ACCESS ? new SceneException(ErrorCode.EVENT_POSTER_NOT_FOUND) : e;
        }
        boolean inFolder = false;
        for (JsonNode parent : body.path("parents")) {
            inFolder |= parent.asString().equals(folderId());
        }
        if (!inFolder || body.path("trashed").asBoolean(false) || !body.hasNonNull("md5Checksum")) {
            throw new SceneException(ErrorCode.EVENT_POSTER_NOT_FOUND);
        }
        DriveFile file = file(body);
        if (file.size() > MAX_FILE_BYTES) {
            throw new SceneException(ErrorCode.PHOTO_TOO_LARGE);
        }
        byte[] content = call(bearer -> rest.get().uri(driveUrl + "/{id}?alt=media", fileId)
                .headers(h -> h.setBearerAuth(bearer))
                .exchange((request, response) -> {
                    if (response.getStatusCode().isError()) {
                        throw new RestClientResponseException("드라이브 파일", response.getStatusCode(), "", null, null, null);
                    }
                    return read(response.getBody());
                }));
        return new Download(file, content);
    }

    private static byte[] read(InputStream body) throws IOException {
        byte[] content = body.readNBytes((int) MAX_FILE_BYTES + 1);
        if (content.length > MAX_FILE_BYTES) {
            throw new SceneException(ErrorCode.PHOTO_TOO_LARGE);
        }
        return content;
    }

    private static DriveFile file(JsonNode file) {
        return new DriveFile(file.path("id").asString(), file.path("name").asString(), file.path("md5Checksum").asString(),
                file.path("size").asLong(0), Instant.parse(file.path("modifiedTime").asString()));
    }

    private String sheetId() {
        return String.valueOf(properties.sheetId()).strip();
    }

    private String folderId() {
        return String.valueOf(properties.posterFolderId()).strip();
    }

    private <T> T call(Function<String, @Nullable T> request) {
        try {
            T body = request.apply(accessToken());
            if (body == null) {
                throw new SceneException(ErrorCode.EVENT_SHEET_UNAVAILABLE);
            }
            return body;
        } catch (RestClientResponseException e) {
            HttpStatusCode status = e.getStatusCode();
            log.warn("구글 요청 실패: {}", status.value());
            throw new SceneException(switch (status.value()) {
                // 탭 이름이 바뀌면 400
                case 400 -> ErrorCode.EVENT_SHEET_LAYOUT;
                case 401 -> {
                    forgetToken();
                    yield ErrorCode.EVENT_SHEET_OFF;
                }
                case 403, 404 -> ErrorCode.EVENT_SHEET_NO_ACCESS;
                default -> ErrorCode.EVENT_SHEET_UNAVAILABLE;
            });
        } catch (RestClientException e) {
            log.warn("구글 요청 실패: {}", e.getClass().getSimpleName());
            throw new SceneException(ErrorCode.EVENT_SHEET_UNAVAILABLE);
        }
    }

    private synchronized void forgetToken() {
        token = null;
    }

    /** 1시간짜리 접근 토큰. 메모리에만 두고 끝나기 5분 전에 새로 받는다 */
    private synchronized String accessToken() {
        if (key == null) {
            throw new SceneException(ErrorCode.EVENT_SHEET_OFF);
        }
        Instant now = clock.instant();
        if (token != null && now.isBefore(token.expiresAt().minus(TOKEN_MARGIN))) {
            return token.value();
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "urn:ietf:params:oauth:grant-type:jwt-bearer");
        try {
            form.add("assertion", assertion(now));
            JsonNode body = rest.post().uri(tokenUrl).contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                    .retrieve().body(JsonNode.class);
            if (body == null || !body.hasNonNull("access_token")) {
                throw new SceneException(ErrorCode.EVENT_SHEET_UNAVAILABLE);
            }
            token = new Token(body.path("access_token").asString(),
                    now.plusSeconds(body.path("expires_in").asLong(TOKEN_LIFETIME.toSeconds())));
            return token.value();
        } catch (RestClientResponseException e) {
            // 400 · 401: 지운 키이거나 메일과 키가 다르다
            log.warn("구글 토큰 받기 실패: {}", e.getStatusCode().value());
            throw new SceneException(e.getStatusCode().is4xxClientError() && e.getStatusCode().value() != 429
                    ? ErrorCode.EVENT_SHEET_OFF : ErrorCode.EVENT_SHEET_UNAVAILABLE);
        } catch (JOSEException e) {
            log.warn("구글 토큰 서명 실패: {}", e.getClass().getSimpleName());
            throw new SceneException(ErrorCode.EVENT_SHEET_OFF);
        }
    }

    private String assertion(Instant now) throws JOSEException {
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256),
                new JWTClaimsSet.Builder().issuer(String.valueOf(properties.clientEmail()).strip()).claim("scope", SCOPES)
                        .audience(tokenUrl).issueTime(Date.from(now)).expirationTime(Date.from(now.plus(TOKEN_LIFETIME)))
                        .build());
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    /** 모양이 틀리면 null: 관리자 기능 때문에 서버를 멈추지 않는다 */
    private static @Nullable PrivateKey privateKey(@Nullable String base64) {
        try {
            return KeyFactory.getInstance("RSA")
                    .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(String.valueOf(base64).strip())));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return null;
        }
    }
}
