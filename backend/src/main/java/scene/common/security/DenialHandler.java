package scene.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import scene.common.error.ErrorCode;
import scene.common.error.ProblemWriter;

/**
 * 필터 단계(경로 규칙)의 401 · 403. 0-1 에러 응답과 같은 모양이고 code는 {@link DenialCodes}가 정한다.
 * 403은 경로 · 회원을 로그에 남긴다 (규칙을 빠뜨린 버그 · 옛 앱의 없어진 경로를 찾으려고).
 */
final class DenialHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    private static final Logger log = LoggerFactory.getLogger(DenialHandler.class);

    private final ProblemWriter problemWriter;

    DenialHandler(ProblemWriter problemWriter) {
        this.problemWriter = problemWriter;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException authException) throws IOException {
        problemWriter.write(request, response, ErrorCode.UNAUTHORIZED);
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
            AccessDeniedException accessDeniedException) throws IOException {
        ErrorCode code = DenialCodes.forCurrentUser();
        if (code.status().value() == 403) {
            log.info("경로 거부 {} {} {} {}", code, request.getMethod(), request.getRequestURI(),
                    DenialCodes.describeCurrentUser());
        }
        problemWriter.write(request, response, code);
    }
}
