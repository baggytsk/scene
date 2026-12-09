package scene.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import scene.TestcontainersConfiguration;
import scene.common.web.RequestIdFilter;
import scene.support.TestSecurityConfiguration;

/**
 * 필터 · 서블릿 단계 에러는 전역 처리기를 지나지 않고 서블릿 컨테이너가 /error로 넘긴다.
 * MockMvc는 이 넘기기를 하지 않아서 실제 HTTP로 확인한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class, ErrorDispatchTest.FailingFilters.class})
class ErrorDispatchTest {

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void 필터에서_던진_예외도_500_problem_json이고_요청_ID가_헤더와_같다() throws Exception {
        HttpResponse<String> response = get("/test/filter/throw");

        assertProblem(response, 500, "INTERNAL_ERROR");
        assertThat(response.body()).doesNotContain("filter secret").doesNotContain("timestamp");
    }

    @Test
    void 필터의_sendError도_같은_모양() throws Exception {
        assertProblem(get("/test/filter/send-error"), 500, "INTERNAL_ERROR");
    }

    @Test
    void 필터의_sendError_401도_같은_모양() throws Exception {
        assertProblem(get("/test/filter/unauthorized"), 401, "UNAUTHORIZED");
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static void assertProblem(HttpResponse<String> response, int status, String code) {
        String requestId = response.headers().firstValue(RequestIdFilter.HEADER).orElseThrow();
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(response.body())
                .contains("\"code\":\"" + code + "\"")
                .contains("\"requestId\":\"" + requestId + "\"")
                .contains("\"status\":" + status);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FailingFilters {

        @Bean
        FilterRegistrationBean<Filter> failingFilter() {
            Filter filter = (request, response, chain) -> {
                String uri = ((jakarta.servlet.http.HttpServletRequest) request).getRequestURI();
                switch (uri) {
                    case "/test/filter/throw" -> throw new IllegalStateException("filter secret");
                    case "/test/filter/send-error" -> ((HttpServletResponse) response).sendError(500);
                    case "/test/filter/unauthorized" -> ((HttpServletResponse) response).sendError(401);
                    default -> chain.doFilter(request, response);
                }
            };
            FilterRegistrationBean<Filter> registration = new FilterRegistrationBean<>(filter);
            registration.addUrlPatterns("/test/filter/*");
            registration.setDispatcherTypes(DispatcherType.REQUEST);
            return registration;
        }
    }
}
