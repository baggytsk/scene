package scene.common.error;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * `/error`: 필터 · 서블릿 단계에서 터져 전역 처리기를 지나지 않은 에러도 같은 모양으로 낸다.
 * 이 빈이 있으면 Boot 기본 BasicErrorController(timestamp · path가 든 JSON)는 빠진다.
 */
@RestController
public class SceneErrorController implements ErrorController {

    private static final Logger log = LoggerFactory.getLogger(SceneErrorController.class);

    @RequestMapping("${server.error.path:/error}")
    ResponseEntity<ProblemDetail> error(HttpServletRequest request) {
        Object status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        // 에러 없이 /error를 직접 부르면 없는 경로로 본다
        int statusCode = status instanceof Integer value ? value : 404;
        ErrorCode code = ErrorCode.forStatus(statusCode);
        if (statusCode >= 500) {
            Object thrown = request.getAttribute(RequestDispatcher.ERROR_EXCEPTION);
            log.error("필터 · 서블릿 단계 에러 {} {}", statusCode,
                    request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI),
                    thrown instanceof Throwable t ? t : null);
        }
        ProblemDetail problem = Problems.of(code, request);
        // 상태는 실제 값을 따른다 (목록에 없는 상태를 가까운 code로 묶어도 상태 코드는 바꾸지 않는다)
        problem.setStatus(statusCode);
        return ResponseEntity.status(statusCode)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }
}
