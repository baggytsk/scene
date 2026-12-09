package scene.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

/**
 * Access 토큰 발급. 회원 · 세션의 공개 ID만 싣는다 (JWT 본문은 누구나 읽는다).
 * {@code typ}으로 다른 용도의 토큰(가입 토큰 등)과 구분한다 (RFC 8725 3.11).
 */
@Component
public class AccessTokens {

    public static final String TYPE = "access+jwt";
    public static final String ISSUER = "scene";
    public static final String SESSION_CLAIM = "sid";
    public static final Duration LIFETIME = Duration.ofMinutes(30);

    private final NimbusJwtEncoder encoder;
    private final Clock clock;

    AccessTokens(NimbusJwtEncoder encoder, Clock clock) {
        this.encoder = encoder;
        this.clock = clock;
    }

    public Issued issue(UUID userPublicId, UUID sessionPublicId) {
        // exp는 초 단위라 발급 시각도 초로 자른다
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        Instant expiresAt = now.plus(LIFETIME);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(userPublicId.toString())
                .claim(SESSION_CLAIM, sessionPublicId.toString())
                .issuedAt(now)
                .expiresAt(expiresAt)
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).type(TYPE).build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new Issued(token, expiresAt);
    }

    public record Issued(String token, Instant expiresAt) {
    }
}
