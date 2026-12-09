package scene.common.security;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
@EnableConfigurationProperties(SceneWebProperties.class)
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, SceneHttpSecurity scene) throws Exception {
        return scene.build(http, SecurityRules.main());
    }

    /** 토큰 발급 · 서명 검증은 로그인 API에서 만든다. 그 전에는 어떤 토큰도 받지 않는다 */
    @Bean
    AccessTokenVerifier accessTokenVerifier() {
        return token -> new AccessTokenVerifier.Invalid();
    }
}
