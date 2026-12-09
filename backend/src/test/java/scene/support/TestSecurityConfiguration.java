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
 * <p>토큰 검증기는 문자열로 결과를 정하는 가짜다 (필터 · 경로 규칙만 보는 테스트용, 진짜 토큰은 {@link TestTokens}).
 * {@code "expired"} → 만료 · {@code "forged"} → 위조 · {@code "valid:<회원 공개 ID>:<세션 공개 ID>"} → 유효.
 * 진짜 토큰 테스트는 이 설정을 import하지 않는다 (가짜 검증기가 @Primary라 진짜를 가린다).
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestSecurityConfiguration {

    public static final String EXPIRED = "expired";
    public static final String FORGED = "forged";

    public static String validTokenFor(TestUsers.TestLogin login) {
        return "valid:" + login.userPublicId() + ":" + login.sessionPublicId();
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
                String[] ids = token.substring(6).split(":");
                try {
                    return new AccessTokenVerifier.Valid(UUID.fromString(ids[0]), UUID.fromString(ids[1]));
                } catch (IllegalArgumentException | ArrayIndexOutOfBoundsException e) {
                    return new AccessTokenVerifier.Invalid();
                }
            }
            return new AccessTokenVerifier.Invalid();
        };
    }
}
