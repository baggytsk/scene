package scene.auth;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import scene.common.security.AccessTokenVerifier;

/**
 * Access 토큰 검증: 서명(HS256) · typ · iss는 디코더가, 만료는 여기서 {@link Clock}으로 본다.
 * 서명이 맞고 만료만 지났으면 {@link Expired}(앱은 refresh), 그 밖의 실패는 {@link Invalid}(다시 로그인).
 * "지금도 유효한가"(세션 · 회원 상태)는 회원 상태 필터가 DB로 본다.
 */
@Component
class JwtAccessTokenVerifier implements AccessTokenVerifier {

    private final NimbusJwtDecoder decoder;
    private final Clock clock;

    JwtAccessTokenVerifier(NimbusJwtDecoder decoder, Clock clock) {
        this.decoder = decoder;
        this.clock = clock;
    }

    @Override
    public Result verify(String token) {
        Jwt jwt;
        try {
            jwt = decoder.decode(token);
        } catch (JwtException e) {
            return new Invalid();
        }
        Instant expiresAt = jwt.getExpiresAt();
        UUID userPublicId = uuid(jwt.getSubject());
        UUID sessionPublicId = uuid(jwt.getClaimAsString(AccessTokens.SESSION_CLAIM));
        if (expiresAt == null || userPublicId == null || sessionPublicId == null) {
            return new Invalid();
        }
        if (!clock.instant().isBefore(expiresAt)) {
            return new Expired();
        }
        return new Valid(userPublicId, sessionPublicId);
    }

    private static UUID uuid(String value) {
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
