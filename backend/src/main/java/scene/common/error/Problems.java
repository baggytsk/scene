package scene.common.error;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ProblemDetail;
import scene.common.web.RequestIdFilter;

/**
 * RFC 9457 본문 만들기. 모든 에러 본문에 `code` · `requestId`가 들어간다.
 */
public final class Problems {

    public static final String CODE = "code";
    public static final String REQUEST_ID = "requestId";

    private Problems() {
    }

    public static ProblemDetail of(ErrorCode code, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(code.status(), code.message());
        problem.setProperty(CODE, code.name());
        problem.setProperty(REQUEST_ID, RequestIdFilter.currentId(request));
        return problem;
    }
}
