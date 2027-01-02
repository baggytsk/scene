package scene.auth.google;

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
import scene.auth.SocialLoginException;

/**
 * 구글 OpenID Connect. 권한은 {@code openid} 하나라 받는 값은 회원 번호({@code sub})뿐이고 이메일 · 이름은 오지 않는다.
 * 구글이 느리면 로그인 요청이 묶이므로 연결 3초 · 응답 5초에서 끊는다 (카카오와 같음).
 */
@Component
@EnableConfigurationProperties(GoogleLoginProperties.class)
public class RestGoogleClient implements GoogleClient {

    static final String AUTHORIZE_URL = "https://accounts.google.com/o/oauth2/v2/auth";
    static final String TOKEN_URL = "https://oauth2.googleapis.com/token";
    static final String USER_URL = "https://openidconnect.googleapis.com/v1/userinfo";

    private final GoogleLoginProperties properties;
    private final RestClient rest;

    @Autowired
    public RestGoogleClient(GoogleLoginProperties properties) {
        this(properties, RestClient.builder().requestFactory(requestFactory()).build());
    }

    /** 테스트용: MockRestServiceServer에 묶인 RestClient */
    RestGoogleClient(GoogleLoginProperties properties, RestClient rest) {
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
    public boolean configured() {
        return properties.configured();
    }

    /**
     * 언제나 계정을 고르게 한다: 폰에 계정이 여럿이면 어느 것으로 가입하는지 보여야 하고, 탈퇴 확인도 사람이 한 번 눌러야 한다.
     * 구글에는 비밀번호를 다시 묻게 하는 값이 없어 탈퇴 확인이 카카오보다 약하다. 30일 안에 취소할 수 있다.
     */
    @Override
    public String authorizeUrl(String state, String codeChallenge, boolean reauthenticate) {
        return UriComponentsBuilder.fromUriString(AUTHORIZE_URL)
                .queryParam("response_type", "code")
                .queryParam("client_id", properties.clientId())
                .queryParam("redirect_uri", properties.redirectUri())
                .queryParam("scope", "openid")
                .queryParam("state", state)
                .queryParam("code_challenge", codeChallenge)
                .queryParam("code_challenge_method", "S256")
                .queryParam("prompt", "select_account")
                .encode().toUriString();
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
                throw new SocialLoginException("구글 토큰 응답에 access_token이 없음", null);
            }
            Map<?, ?> user = rest.get().uri(USER_URL)
                    .header("Authorization", "Bearer " + accessToken)
                    .retrieve()
                    .body(Map.class);
            if (user == null || !(user.get("sub") instanceof String sub) || sub.isBlank()) {
                throw new SocialLoginException("구글 회원 응답에 sub가 없음", null);
            }
            return sub;
        } catch (RestClientException e) {
            throw new SocialLoginException("구글 요청 실패: " + e.getClass().getSimpleName(), e);
        }
    }
}
