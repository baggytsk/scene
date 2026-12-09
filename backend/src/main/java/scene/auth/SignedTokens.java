package scene.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.SecretKey;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTypeValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

/**
 * Access 말고 서버가 서명해서 잠깐 맡기는 값 (OAuth 상태 쿠키 · 가입 토큰). Access와 같은 키를 쓰고
 * {@code typ}으로 용도를 가른다: 가입 토큰을 Access 자리에 넣어도 typ이 달라 통과하지 못한다 (RFC 8725 3.11).
 * 만료는 Access와 같이 주입한 {@link Clock}으로 본다.
 */
@Component
class SignedTokens {

    private final NimbusJwtEncoder encoder;
    private final SecretKey key;
    private final Clock clock;
    private final Map<String, NimbusJwtDecoder> decoders = new ConcurrentHashMap<>();

    SignedTokens(NimbusJwtEncoder encoder, SecretKey accessTokenKey, Clock clock) {
        this.encoder = encoder;
        this.key = accessTokenKey;
        this.clock = clock;
    }

    Signed sign(String type, Duration lifetime, Map<String, Object> claims) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        Instant expiresAt = now.plus(lifetime);
        JwtClaimsSet.Builder builder = JwtClaimsSet.builder()
                .issuer(AccessTokens.ISSUER)
                .issuedAt(now)
                .expiresAt(expiresAt);
        claims.forEach(builder::claim);
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).type(type).build();
        return new Signed(encoder.encode(JwtEncoderParameters.from(header, builder.build())).getTokenValue(),
                expiresAt);
    }

    /** 서명 · typ · 발급자가 맞고 만료 전이면 클레임. 아니면 빈 값 (이유를 구분하지 않는다) */
    Optional<Map<String, Object>> read(String type, String token) {
        Jwt jwt;
        try {
            jwt = decoders.computeIfAbsent(type, this::decoder).decode(token);
        } catch (JwtException e) {
            return Optional.empty();
        }
        Instant expiresAt = jwt.getExpiresAt();
        if (expiresAt == null || !clock.instant().isBefore(expiresAt)) {
            return Optional.empty();
        }
        return Optional.of(jwt.getClaims());
    }

    private NimbusJwtDecoder decoder(String type) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTypeValidator(type), new JwtIssuerValidator(AccessTokens.ISSUER)));
        return decoder;
    }

    record Signed(String token, Instant expiresAt) {
    }
}
