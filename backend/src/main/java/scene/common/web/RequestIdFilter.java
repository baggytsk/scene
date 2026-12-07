package scene.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 요청마다 ID를 만들어 요청 속성 · 로그(MDC) · 응답 헤더에 넣는다. 에러 본문의 `requestId`도 이 값이다.
 *
 * <ul>
 *   <li>들어온 X-Request-Id는 쓰지 않는다. 밖에서 넣은 값을 로그에 쓰면 로그 위조 · 줄바꿈 주입이 된다.</li>
 *   <li>맨 앞에서 돈다. 뒤에 올 Security 필터의 401 · 403에도 ID가 붙게.</li>
 *   <li>`/error`(ERROR 디스패치)에서도 돈다. 그때는 새로 만들지 않고 요청 속성의 ID를 MDC에 다시 넣는다.
 *       첫 요청의 finally가 MDC를 이미 지웠기 때문이다.</li>
 * </ul>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-Id";
    public static final String MDC_KEY = "requestId";
    static final String ATTRIBUTE = RequestIdFilter.class.getName() + ".id";

    /** 이 요청의 ID. 필터를 거치지 않은 요청(일부 테스트)이면 null */
    public static String currentId(HttpServletRequest request) {
        return (String) request.getAttribute(ATTRIBUTE);
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String id = currentId(request);
        if (id == null) {
            id = UUID.randomUUID().toString();
            request.setAttribute(ATTRIBUTE, id);
        }
        // 에러 처리 중에 헤더가 비워졌을 수 있어 ERROR 디스패치에서도 다시 넣는다
        if (!response.containsHeader(HEADER)) {
            response.setHeader(HEADER, id);
        }
        MDC.put(MDC_KEY, id);
        try {
            chain.doFilter(request, response);
        } finally {
            // 안 지우면 스레드를 다시 쓸 때 다른 요청 로그에 이 ID가 붙는다
            MDC.remove(MDC_KEY);
        }
    }

    @Override
    protected void doFilterNestedErrorDispatch(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        doFilterInternal(request, response, chain);
    }
}
