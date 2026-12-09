package scene.auth.kakao;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * 카카오 REST API. 쓰는 값은 회원번호({@code id})뿐이고 동의 항목(닉네임 · 사진 · 이메일)은 받지 않는다.
 * 카카오가 느리면 로그인 요청이 묶이므로 연결 3초 · 응답 5초에서 끊는다.
 */
@Component
@EnableConfigurationProperties(KakaoProperties.class)
public class RestKakaoClient implements KakaoClient {

    static final String AUTHORIZE_URL = "https://kauth.kakao.com/oauth/authorize";
    static final String TOKEN_URL = "https://kauth.kakao.com/oauth/token";
    static final String USER_URL = "https://kapi.kakao.com/v2/user/me";

    private final KakaoProperties properties;
    private final RestClient rest;

    @Autowired
    public RestKakaoClient(KakaoProperties properties) {
        this(properties, RestClient.builder().requestFactory(requestFactory()).build());
    }

    /** 테스트용: MockRestServiceServer에 묶인 RestClient */
    RestKakaoClient(KakaoProperties properties, RestClient rest) {
        this.properties = properties;
        this.rest = rest;
    }

    private static JdkClientHttpRequestFactory requestFactory() {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        return factory;
    }

    @Override
    public String authorizeUrl(String state, String codeChallenge) {
        return UriComponentsBuilder.fromUriString(AUTHORIZE_URL)
                .queryParam("response_type", "code")
                .queryParam("client_id", properties.clientId())
                .queryParam("redirect_uri", properties.redirectUri())
                .queryParam("state", state)
                .queryParam("code_challenge", codeChallenge)
                .queryParam("code_challenge_method", "S256")
                .encode()
                .toUriString();
    }

    @Override
    public String fetchUserId(String code, String codeVerifier) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("client_id", properties.clientId());
        form.add("client_secret", properties.clientSecret());
        form.add("redirect_uri", properties.redirectUri());
        form.add("code", code);
        form.add("code_verifier", codeVerifier);
        try {
            Map<?, ?> token = rest.post().uri(TOKEN_URL)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(Map.class);
            if (token == null || !(token.get("access_token") instanceof String accessToken)) {
                throw new KakaoLoginException("카카오 토큰 응답에 access_token이 없음");
            }
            Map<?, ?> user = rest.get().uri(USER_URL)
                    .header("Authorization", "Bearer " + accessToken)
                    .retrieve()
                    .body(Map.class);
            if (user == null || !(user.get("id") instanceof Number id)) {
                throw new KakaoLoginException("카카오 회원 응답에 id가 없음");
            }
            return Long.toString(id.longValue());
        } catch (RestClientException e) {
            throw new KakaoLoginException("카카오 요청 실패: " + e.getClass().getSimpleName(), e);
        }
    }
}
