package scene.support;

import java.util.UUID;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import scene.common.security.AccessTokenVerifier;
import scene.common.security.SceneAuthorities;
import scene.common.security.SceneHttpSecurity;

/**
 * 테스트 전용 경로(/test/**)의 필터 체인. 본 체인과 **같은 필터 · 같은 거부 응답**을 쓰고 경로 규칙만 테스트용이다.
 * 본 체인보다 먼저 맞춰 보도록 순서를 앞에 둔다.
 *
 * <p>토큰 검증기는 문자열로 결과를 정하는 가짜다 (진짜 서명 검증은 로그인 API).
 * {@code "expired"} → 만료 · {@code "forged"} → 위조 · {@code "valid:<회원 공개 ID>"} → 유효.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestSecurityConfiguration {

    public static final String EXPIRED = "expired";
    public static final String FORGED = "forged";

    public static String validTokenFor(UUID userPublicId) {
        return "valid:" + userPublicId;
    }

    @Bean
    @Order(1)
    SecurityFilterChain testSecurityFilterChain(HttpSecurity http, SceneHttpSecurity scene) throws Exception {
        http.securityMatcher("/test/**");
        return scene.build(http, auth -> auth
                .requestMatchers("/test/errors/**", "/test/filter/**", "/test/public/**", "/test/methods/**")
                .permitAll()
                .requestMatchers("/test/active/**").hasAuthority(SceneAuthorities.ACTIVE)
                .requestMatchers("/test/self/**").hasAnyAuthority(
                        SceneAuthorities.ACTIVE, SceneAuthorities.WITHDRAWAL_PENDING, SceneAuthorities.SUSPENDED)
                .anyRequest().denyAll());
    }

    @Bean
    @Primary
    AccessTokenVerifier fakeAccessTokenVerifier() {
        return token -> {
            if (token.equals(EXPIRED)) {
                return new AccessTokenVerifier.Expired();
            }
            if (token.startsWith("valid:")) {
                try {
                    return new AccessTokenVerifier.Valid(UUID.fromString(token.substring(6)), UUID.randomUUID());
                } catch (IllegalArgumentException e) {
                    return new AccessTokenVerifier.Invalid();
                }
            }
            return new AccessTokenVerifier.Invalid();
        };
    }
}
