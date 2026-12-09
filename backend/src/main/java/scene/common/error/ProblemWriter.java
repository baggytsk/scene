package scene.common.error;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * 필터 · 401/403 처리기처럼 컨트롤러 밖에서 에러 응답을 직접 쓰는 곳은 모두 이것을 쓴다.
 * Boot가 만든 JsonMapper를 써야 컨트롤러 응답과 같은 모양(`code` · `requestId`가 최상위)이 된다.
 */
@Component
public class ProblemWriter {

    private final JsonMapper jsonMapper;

    public ProblemWriter(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public void write(HttpServletRequest request, HttpServletResponse response, ErrorCode code) throws IOException {
        response.setStatus(code.status().value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getOutputStream().write(jsonMapper.writeValueAsBytes(Problems.of(code, request)));
        response.flushBuffer();
    }
}
