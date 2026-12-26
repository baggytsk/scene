package scene.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import scene.common.error.ErrorCode;
import scene.common.error.ProblemWriter;

/**
 * Access 토큰에서 "누구인지"(공개 ID)만 꺼낸다. 상태 확인은 다음 필터({@link MemberStatusFilter}).
 *
 * <ul>
 *   <li>토큰이 없으면 아무것도 안 한다 (익명).</li>
 *   <li>토큰을 보냈는데 만료면 공개 경로에서도 401 TOKEN_EXPIRED, 위조 · 형식 오류면 401 SESSION_ENDED.
 *       익명으로 넘기면 공개 화면이 조용히 비로그인으로 보여 앱이 refresh할 때를 모른다.</li>
 *   <li>거부는 예외를 던지지 않고 바로 쓴다. 이 필터 앞에서 던진 예외는 ExceptionTranslationFilter가 못 잡는다.</li>
 *   <li>Authorization 헤더가 있으면 그것만 보고 쿠키는 무시한다.</li>
 *   <li>{@link SecurityRules#SKIP_ACCESS_TOKEN} 경로(refresh · 로그아웃 · OAuth)는 읽지 않는다. 만료된 뒤에 부르는 경로다.</li>
 * </ul>
 *
 * <p>빈으로 만들지 않는다. 빈이면 Boot가 서블릿 필터로도 등록해 한 요청에 두 번 돈다.
 */
final class AccessTokenFilter extends OncePerRequestFilter {

    private static final String BEARER = "Bearer ";

    private final AccessTokenVerifier verifier;
    private final ProblemWriter problemWriter;

    AccessTokenFilter(AccessTokenVerifier verifier, ProblemWriter problemWriter) {
        this.verifier = verifier;
        this.problemWriter = problemWriter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return SecurityRules.SKIP_ACCESS_TOKEN.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        String token;
        if (header != null) {
            // 인증 방식 이름은 대소문자를 가리지 않는다 (RFC 9110 11.1)
            if (!header.regionMatches(true, 0, BEARER, 0, BEARER.length()) || header.length() == BEARER.length()) {
                problemWriter.write(request, response, ErrorCode.UNAUTHORIZED);
                return;
            }
            token = header.substring(BEARER.length());
        } else {
            token = cookieValue(request, AuthCookies.ACCESS);
        }
        if (token == null) {
            chain.doFilter(request, response);
            return;
        }

        switch (verifier.verify(token)) {
            case AccessTokenVerifier.Valid valid -> {
                SecurityContextHolder.getContext()
                        .setAuthentication(new TokenHolder(valid.userPublicId(), valid.sessionPublicId()));
                chain.doFilter(request, response);
            }
            case AccessTokenVerifier.Expired expired -> problemWriter.write(request, response, ErrorCode.TOKEN_EXPIRED);
            case AccessTokenVerifier.Invalid invalid -> problemWriter.write(request, response, ErrorCode.SESSION_ENDED);
        }
    }

    static @Nullable String cookieValue(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName()) && !cookie.getValue().isEmpty()) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
