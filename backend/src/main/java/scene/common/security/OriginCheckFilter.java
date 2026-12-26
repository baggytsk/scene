package scene.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.web.filter.OncePerRequestFilter;
import scene.common.error.ErrorCode;
import scene.common.error.ProblemWriter;

/**
 * CSRF 막기 (Spring CSRF 토큰 대신). 바꾸는 요청(POST · PUT · PATCH · DELETE)에 우리 인증 쿠키가
 * 하나라도 실려 있으면 Origin이 허용 목록에 있어야 한다. 없거나 목록 밖이면 403 ORIGIN_NOT_ALLOWED.
 *
 * <p>기준을 "인증이 쿠키에서 왔나"가 아니라 "쿠키가 실려 있나"로 둔다. 그래야 Access 없이 Refresh 쿠키만
 * 오는 /auth/refresh · /auth/logout도 검사된다. 앱은 쿠키를 받지 않아(웹 경로에서만 굽는다) 이 검사에 걸리지 않는다.
 */
final class OriginCheckFilter extends OncePerRequestFilter {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    private final Set<String> allowedOrigins;
    private final ProblemWriter problemWriter;

    OriginCheckFilter(Set<String> allowedOrigins, ProblemWriter problemWriter) {
        this.allowedOrigins = Set.copyOf(allowedOrigins);
        this.problemWriter = problemWriter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!SAFE_METHODS.contains(request.getMethod()) && carriesAuthCookie(request)) {
            String origin = request.getHeader(HttpHeaders.ORIGIN);
            if (origin == null || !allowedOrigins.contains(origin)) {
                logger.info("Origin 거부: " + request.getMethod() + " " + request.getRequestURI());
                problemWriter.write(request, response, ErrorCode.ORIGIN_NOT_ALLOWED);
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private static boolean carriesAuthCookie(HttpServletRequest request) {
        return AccessTokenFilter.cookieValue(request, AuthCookies.ACCESS) != null
                || AccessTokenFilter.cookieValue(request, AuthCookies.REFRESH) != null
                || AccessTokenFilter.cookieValue(request, AuthCookies.SIGNUP) != null
                || AccessTokenFilter.cookieValue(request, AuthCookies.WITHDRAWAL) != null;
    }
}
