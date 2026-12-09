package scene.common.security;

import jakarta.servlet.DispatcherType;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import scene.common.error.ProblemWriter;
import scene.common.web.RequestIdFilter;

/**
 * 필터 체인 조립. 본 체인과 테스트 체인이 같은 필터 · 같은 거부 응답을 쓰고 경로 규칙만 다르게 하려고 한곳에 둔다.
 *
 * <p>필터 순서: Origin 검사 → CORS → Access 토큰 → 회원 상태 → 인가(경로 규칙).
 * 토큰 · 상태 필터가 직접 쓴 401에도 CORS 헤더가 붙도록 CORS 뒤, 인가 앞에 둔다.
 * 허용 목록 밖 출처의 쿠키 요청은 CORS 헤더 없이 403 ORIGIN_NOT_ALLOWED (읽게 해 줄 이유가 없다).
 */
@Component
public class SceneHttpSecurity {

    private final AccessTokenVerifier verifier;
    private final MemberStatusReader memberStatusReader;
    private final ProblemWriter problemWriter;
    private final SceneWebProperties webProperties;
    private final Clock clock;

    SceneHttpSecurity(AccessTokenVerifier verifier, MemberStatusReader memberStatusReader,
            ProblemWriter problemWriter, SceneWebProperties webProperties, Clock clock) {
        this.verifier = verifier;
        this.memberStatusReader = memberStatusReader;
        this.problemWriter = problemWriter;
        this.webProperties = webProperties;
        this.clock = clock;
    }

    public SecurityFilterChain build(HttpSecurity http,
            Customizer<AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry> rules)
            throws Exception {
        DenialHandler denialHandler = new DenialHandler(problemWriter);
        http
                // 토큰 방식(ADR-008). 기본값은 로그인 화면 · 세션을 만든다
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                // CSRF 토큰 대신 Origin 검사 (OriginCheckFilter)
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsSource()))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(denialHandler)
                        .accessDeniedHandler(denialHandler))
                .addFilterBefore(new MemberStatusFilter(memberStatusReader, problemWriter, clock), AuthorizationFilter.class)
                .addFilterBefore(new AccessTokenFilter(verifier, problemWriter), MemberStatusFilter.class)
                // CORS 필터보다 앞: 뒤에 두면 다른 출처 요청을 CORS 필터가 먼저 본문 없는 403으로 막아 code가 안 나간다
                .addFilterBefore(new OriginCheckFilter(new HashSet<>(webProperties.allowedOrigins()), problemWriter),
                        CorsFilter.class)
                .authorizeHttpRequests(auth -> {
                    // Security는 모든 디스패치에 인가를 건다. 안 열면 500 · 404가 /error로 넘어갈 때 다시 막혀 401 · 403이 된다
                    auth.dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD).permitAll();
                    rules.customize(auth);
                });
        return http.build();
    }

    private UrlBasedCorsConfigurationSource corsSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(webProperties.allowedOrigins());
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
        config.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE));
        config.setAllowCredentials(true);
        // 웹이 요청 ID를 읽게
        config.setExposedHeaders(List.of(RequestIdFilter.HEADER));
        config.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
