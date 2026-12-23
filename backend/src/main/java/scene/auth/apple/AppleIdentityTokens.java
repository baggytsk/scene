package scene.auth.apple;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.DefaultResourceRetriever;
import java.net.MalformedURLException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

/**
 * 애플 ID 토큰 검증: 서명(애플 공개 키, RS256만) · 발급자 · 대상(우리 앱) · 만료 · 발급된 지 10분 안.
 * nonce는 돌려주고 부르는 쪽이 비교한다. 이메일 · 이름은 요청하지 않고, 와도 읽지 않는다.
 *
 * <p>공개 키는 받아 두고 쓰며, 처음 보는 키 번호가 오면 다시 받는다 (다시 받는 횟수는 라이브러리가 제한).
 */
@Component
@EnableConfigurationProperties(AppleProperties.class)
public class AppleIdentityTokens {

    static final String ISSUER = "https://appleid.apple.com";
    static final URI KEYS_URI = URI.create("https://appleid.apple.com/auth/keys");
    static final Duration MAX_AGE = Duration.ofMinutes(10);
    static final Duration CLOCK_SKEW = Duration.ofSeconds(60);

    /** 토큰 하나를 받아 줄 수 있는 가장 긴 시간 (앞뒤 시계 오차 포함). 쓴 nonce는 이보다 오래 기억한다 */
    public static final Duration ACCEPTED_FOR = MAX_AGE.plus(CLOCK_SKEW.multipliedBy(2));

    private final NimbusJwtDecoder decoder;

    @Autowired
    public AppleIdentityTokens(AppleProperties properties, Clock clock) {
        this(properties, clock, KEYS_URI);
    }

    /** 테스트용: 공개 키 주소를 바꾼다 */
    public AppleIdentityTokens(AppleProperties properties, Clock clock, URI keysUri) {
        this.decoder = NimbusJwtDecoder.withJwkSource(keys(keysUri)).jwsAlgorithm(SignatureAlgorithm.RS256).build();
        JwtTimestampValidator timestamps = new JwtTimestampValidator(CLOCK_SKEW);
        timestamps.setClock(clock);
        timestamps.setAllowEmptyExpiryClaim(false);
        this.decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtIssuerValidator(ISSUER),
                new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                        aud -> aud != null && aud.stream().anyMatch(properties.clientIds()::contains)),
                timestamps,
                new JwtClaimValidator<Instant>(JwtClaimNames.IAT, issuedAt -> recent(issuedAt, clock.instant()))));
    }

    /**
     * @throws AppleLoginException 검증에 실패했거나 공개 키를 읽지 못하면
     */
    public Identity verify(String identityToken) {
        Jwt jwt;
        try {
            jwt = decoder.decode(identityToken);
        } catch (BadJwtException e) {
            throw AppleLoginException.rejected("ID 토큰 거절: " + e.getMessage(), e);
        } catch (JwtException e) {
            throw AppleLoginException.unavailable("애플 공개 키를 읽지 못함", e);
        }
        if (jwt.getSubject() == null || jwt.getSubject().isBlank()) {
            throw AppleLoginException.rejected("ID 토큰에 sub가 없음", null);
        }
        return new Identity(jwt.getSubject(), jwt.getClaimAsString("nonce"));
    }

    private static boolean recent(@Nullable Instant issuedAt, Instant now) {
        return issuedAt != null
                && !issuedAt.isAfter(now.plus(CLOCK_SKEW))
                && issuedAt.isAfter(now.minus(MAX_AGE).minus(CLOCK_SKEW));
    }

    /** 애플이 느리면 로그인 요청이 묶이므로 연결 3초 · 응답 5초에서 끊는다 (카카오와 같음) */
    private static JWKSource<SecurityContext> keys(URI uri) {
        try {
            return JWKSourceBuilder.create(uri.toURL(), new DefaultResourceRetriever(3_000, 5_000, 50 * 1024)).build();
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException(e);
        }
    }

    /**
     * @param userId 애플 사용자 ID ({@code sub}). 개발자 팀 안에서 같다
     * @param nonce 앱이 애플에 넘긴 값. 없으면 null
     */
    public record Identity(String userId, @Nullable String nonce) {
    }
}
