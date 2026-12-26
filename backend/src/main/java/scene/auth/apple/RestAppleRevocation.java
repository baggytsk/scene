package scene.auth.apple;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.http.HttpClient;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * 애플 코드 교환 · 토큰 회수 (Sign in with Apple REST API). 요청마다 우리 비밀 키로 서명한 짧은 증명(client_secret)을 함께 보낸다.
 * 앱이 직접 연 로그인이라 {@code redirect_uri}는 보내지 않는다.
 */
@Component
public class RestAppleRevocation implements AppleRevocation {

    static final String TOKEN_URL = "https://appleid.apple.com/auth/token";
    static final String REVOKE_URL = "https://appleid.apple.com/auth/revoke";
    private static final String AUDIENCE = "https://appleid.apple.com";
    private static final Duration SECRET_LIFETIME = Duration.ofMinutes(5);
    private static final Pattern INVALID_GRANT = Pattern.compile("\"error\"\\s*:\\s*\"invalid_grant\"");
    private static final Logger log = LoggerFactory.getLogger(RestAppleRevocation.class);

    private final AppleProperties properties;
    private final @Nullable ECPrivateKey key;
    private final AppleIdentityTokens identityTokens;
    private final RestClient rest;
    private final Clock clock;

    @Autowired
    public RestAppleRevocation(AppleProperties properties, AppleIdentityTokens identityTokens, Clock clock) {
        this(properties, identityTokens, clock, RestClient.builder().requestFactory(requestFactory()).build());
    }

    /** 테스트용: MockRestServiceServer에 묶인 RestClient */
    RestAppleRevocation(AppleProperties properties, AppleIdentityTokens identityTokens, Clock clock, RestClient rest) {
        this.properties = properties;
        this.key = properties.canRevoke() ? privateKey(properties.privateKey()) : null;
        this.identityTokens = identityTokens;
        this.clock = clock;
        this.rest = rest;
    }

    private static JdkClientHttpRequestFactory requestFactory() {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        return factory;
    }

    @Override
    public Confirmed confirm(String authorizationCode) {
        if (key == null) {
            throw AppleLoginException.unavailable("scene.apple 키가 없다", null);
        }
        Map<?, ?> tokens;
        try {
            MultiValueMap<String, String> exchange = form();
            exchange.add("grant_type", "authorization_code");
            exchange.add("code", authorizationCode);
            tokens = rest.post().uri(TOKEN_URL)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(exchange)
                    .retrieve()
                    .body(Map.class);
        } catch (HttpClientErrorException.BadRequest e) {
            // 코드 탓(invalid_grant)과 우리 키 탓(invalid_client)이 같은 400으로 온다
            if (INVALID_GRANT.matcher(e.getResponseBodyAsString()).find()) {
                throw AppleLoginException.rejected("애플이 인가 코드를 거절함", null);
            }
            throw AppleLoginException.unavailable("애플 코드 교환 거절: 키 설정을 확인", null);
        } catch (RestClientException | JOSEException e) {
            // 메시지에 코드 · 토큰이 섞일 수 있어 종류만 남긴다
            throw AppleLoginException.unavailable("애플 코드 교환 실패: " + e.getClass().getSimpleName(), null);
        }
        if (tokens == null || !(tokens.get("id_token") instanceof String idToken)
                || !(tokens.get("refresh_token") instanceof String refreshToken)) {
            throw AppleLoginException.unavailable("애플 토큰 응답에 필요한 값이 없음", null);
        }
        return new Confirmed(identityTokens.verify(idToken).userId(), refreshToken);
    }

    @Override
    public boolean disconnect(Confirmed confirmed) {
        try {
            MultiValueMap<String, String> revoke = form();
            revoke.add("token", confirmed.refreshToken());
            revoke.add("token_type_hint", "refresh_token");
            rest.post().uri(REVOKE_URL)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(revoke)
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (RestClientException | JOSEException e) {
            log.warn("애플 연결 끊기 실패: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    private MultiValueMap<String, String> form() throws JOSEException {
        String clientId = properties.clientIds().getFirst();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret(clientId));
        return form;
    }

    private String clientSecret(String clientId) throws JOSEException {
        Instant now = clock.instant();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(properties.keyId()).build(),
                new JWTClaimsSet.Builder().issuer(properties.teamId()).subject(clientId).audience(AUDIENCE)
                        .issueTime(Date.from(now)).expirationTime(Date.from(now.plus(SECRET_LIFETIME))).build());
        jwt.sign(new ECDSASigner(key));
        return jwt.serialize();
    }

    /** 잘못된 키는 탈퇴할 때가 아니라 서버가 뜰 때 알게 한다. 메시지에 키를 넣지 않는다 */
    private static ECPrivateKey privateKey(String base64) {
        try {
            return (ECPrivateKey) KeyFactory.getInstance("EC")
                    .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64.strip())));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("scene.apple.private-key가 PKCS#8 EC 키(Base64 한 줄)가 아니다");
        }
    }
}
