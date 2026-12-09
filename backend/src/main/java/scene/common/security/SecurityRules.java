package scene.common.security;

import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;

import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * 열린 경로는 모두 이 파일 한 곳에 있다. 기본은 거부(마지막 줄 denyAll)라서 새 컨트롤러를 만들고
 * 여기에 줄을 더하지 않으면 열리지 않고 막힌다 (비로그인 401 · 로그인 403 FORBIDDEN).
 *
 * <p>기능 PR은 자기 경로를 여기에 더한다. 위에서부터 처음 맞는 줄이 이기므로 좁은 경로를 먼저 쓴다.
 */
public final class SecurityRules {

    /** Access 토큰을 읽지 않는 경로. 만료된 뒤에 부르는 refresh · 로그아웃 · 로그인(OAuth · 토큰 교환) */
    static final RequestMatcher SKIP_ACCESS_TOKEN = PathPatternRequestMatcher.withDefaults().matcher("/auth/**");

    /** 계정 상태와 상관없이 본인이 쓸 수 있는 권한 (활동 · 탈퇴 대기 · 정지) */
    private static final String[] ANY_MEMBER =
            {SceneAuthorities.ACTIVE, SceneAuthorities.WITHDRAWAL_PENDING, SceneAuthorities.SUSPENDED};

    private SecurityRules() {
    }

    static Customizer<AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry> main() {
        return auth -> auth
                // 운영 확인
                .requestMatchers(GET, "/actuator/health").permitAll()
                // 로그인 · refresh · 로그아웃: Access 대신 OAuth 응답 · 가입 토큰 · Refresh 토큰을 본다
                .requestMatchers("/auth/**").permitAll()
                // API 문서 (springdoc). 기본 꺼짐이라 local 프로필이 아니면 404
                .requestMatchers(GET, "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                // 내 정보 보기: 탈퇴 대기 · 정지 본인도 (정지 사유 · 기간 · 복구 안내)
                .requestMatchers(GET, "/me").hasAnyAuthority(ANY_MEMBER)
                // 탈퇴 복구: 탈퇴 대기 본인만
                .requestMatchers(DELETE, "/me/withdrawal").hasAuthority(SceneAuthorities.WITHDRAWAL_PENDING)
                .anyRequest().denyAll();
    }
}
