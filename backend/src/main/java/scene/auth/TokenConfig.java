package scene.auth;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTypeValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Access 토큰 서명 키 · 발급기 · 검증기. 서명과 검증이 이 서버 한 곳이라 대칭 키(HS256)를 쓴다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AuthProperties.class)
class TokenConfig {

    private static final Logger log = LoggerFactory.getLogger(TokenConfig.class);
    private static final int MIN_KEY_BYTES = 32;

    @Bean
    SecretKey accessTokenKey(AuthProperties properties) {
        String secret = properties.tokenSecret();
        if (secret == null || secret.isBlank()) {
            if (!properties.generateDevSecret()) {
                throw new IllegalStateException("scene.auth.token-secret이 없습니다 (Base64, 32바이트 이상)");
            }
            byte[] random = new byte[MIN_KEY_BYTES];
            new SecureRandom().nextBytes(random);
            log.warn("개발용 토큰 키를 무작위로 만들었습니다. 재시작하면 로그인이 풀립니다");
            return new SecretKeySpec(random, "HmacSHA256");
        }
        byte[] bytes = Base64.getDecoder().decode(secret);
        if (bytes.length < MIN_KEY_BYTES) {
            throw new IllegalStateException("scene.auth.token-secret은 32바이트 이상이어야 합니다");
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    NimbusJwtEncoder accessTokenEncoder(SecretKey accessTokenKey) {
        return NimbusJwtEncoder.withSecretKey(accessTokenKey).build();
    }

    /**
     * 서명(HS256만) · typ · iss만 본다. 만료는 {@link JwtAccessTokenVerifier}가 {@link Clock}으로 따로 본다.
     * {@code JwtValidators.*}는 쓰지 않는다: 시스템 시계 · 60초 오차의 만료 검사가 끼어 만료 토큰이 위조로 나간다.
     */
    @Bean
    NimbusJwtDecoder accessTokenDecoder(SecretKey accessTokenKey) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(accessTokenKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTypeValidator(AccessTokens.TYPE),
                new JwtIssuerValidator(AccessTokens.ISSUER)));
        return decoder;
    }
}
