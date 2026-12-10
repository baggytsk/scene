package scene.common.security;

import java.time.Clock;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import scene.common.error.ProblemWriter;
import scene.photo.PhotoRepository;
import scene.photo.PhotoUploadFilter;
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
    SecurityFilterChain securityFilterChain(HttpSecurity http, SceneHttpSecurity scene, PhotoRepository photos,
            ProblemWriter problemWriter, Clock clock) throws Exception {
        // 사진 업로드 한도: 인가(경로 규칙) 뒤, 본문을 읽기 전
        http.addFilterAfter(new PhotoUploadFilter(photos, problemWriter, clock), AuthorizationFilter.class);
        return scene.build(http, SecurityRules.main());
    }
}
