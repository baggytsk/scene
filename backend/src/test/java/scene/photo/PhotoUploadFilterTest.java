package scene.photo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.servlet.FilterChain;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import scene.common.error.ProblemWriter;
import scene.common.security.SceneAuthentication;
import tools.jackson.databind.json.JsonMapper;

/** 본문을 읽기 전의 한도. 다음 필터(체인) 안에서 다시 들어오는 요청으로 '동시에'를 만든다 */
class PhotoUploadFilterTest {

    final PhotoRepository photos = mock(PhotoRepository.class);
    final PhotoUploadFilter filter =
            new PhotoUploadFilter(photos, new ProblemWriter(JsonMapper.builder().build()), Clock.systemUTC());

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 길이가_한도를_넘으면_본문을_읽기_전에_413() throws Exception {
        login(1);
        MockHttpServletRequest request = upload();
        request.setContent(new byte[(int) PhotoUploadFilter.MAX_REQUEST_BYTES + 1]);

        MockHttpServletResponse response = run(request, (req, res) -> {
            throw new AssertionError("체인까지 오면 안 된다");
        });

        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getContentAsString()).contains("\"code\":\"PHOTO_TOO_LARGE\"");
    }

    @Test
    void 같은_사람이_동시에_두_번_올리면_두_번째는_429() throws Exception {
        login(1);
        List<MockHttpServletResponse> inner = new ArrayList<>();

        MockHttpServletResponse outer = run(upload(), (req, res) -> inner.add(run(upload(), (r, s) -> { })));

        assertThat(outer.getStatus()).isEqualTo(200);
        assertThat(inner.getFirst().getStatus()).isEqualTo(429);
        assertThat(inner.getFirst().getContentAsString()).contains("\"code\":\"TOO_MANY_REQUESTS\"");
    }

    @Test
    void 받기_자리가_다_차면_기다리지_않고_503() throws Exception {
        List<MockHttpServletResponse> responses = new ArrayList<>();

        nested(1, responses);

        // 1~6번은 자리를 잡고, 7번째는 503
        assertThat(responses.getFirst().getStatus()).isEqualTo(503);
        assertThat(responses.getFirst().getContentAsString()).contains("\"code\":\"SERVICE_UNAVAILABLE\"");
        assertThat(responses.subList(1, responses.size())).extracting(MockHttpServletResponse::getStatus)
                .containsOnly(200);
        assertThat(filter.availableReceiveSlots()).isEqualTo(PhotoUploadFilter.RECEIVE_SLOTS);
    }

    @Test
    void 체인에서_예외가_나도_자리와_한_사람_잠금이_풀린다() throws Exception {
        login(1);
        try {
            run(upload(), (req, res) -> {
                throw new IllegalStateException("처리 실패");
            });
        } catch (IllegalStateException expected) {
            // 체인 예외는 그대로 위로 간다
        }

        assertThat(filter.availableReceiveSlots()).isEqualTo(PhotoUploadFilter.RECEIVE_SLOTS);
        assertThat(run(upload(), (req, res) -> { }).getStatus()).isEqualTo(200);
    }

    @Test
    void photos가_아닌_multipart는_415_아니면_건너뜀() throws Exception {
        MockHttpServletRequest other = new MockHttpServletRequest("POST", "/me");
        other.setContentType("multipart/form-data; boundary=x");
        assertThat(run(other, (req, res) -> { }).getStatus()).isEqualTo(415);

        MockHttpServletRequest json = new MockHttpServletRequest("POST", "/me");
        json.setContentType("application/json");
        assertThat(run(json, (req, res) -> { }).getStatus()).isEqualTo(200);
    }

    @Test
    void 하루_한도는_회원_50장_서비스_관리자_200장() throws Exception {
        login(1);
        when(photos.countByOwnerUserIdAndCreatedAtAfter(anyLong(), any())).thenReturn(50L);
        assertThat(run(upload(), (req, res) -> { }).getStatus()).isEqualTo(429);

        SceneAuthentication admin = mock(SceneAuthentication.class);
        when(admin.userId()).thenReturn(2L);
        when(admin.serviceAdmin()).thenReturn(true);
        SecurityContextHolder.getContext().setAuthentication(admin);
        when(photos.countByOwnerUserIdAndCreatedAtAfter(anyLong(), any())).thenReturn(199L);
        assertThat(run(upload(), (req, res) -> { }).getStatus()).isEqualTo(200);
        when(photos.countByOwnerUserIdAndCreatedAtAfter(anyLong(), any())).thenReturn(200L);
        assertThat(run(upload(), (req, res) -> { }).getStatus()).isEqualTo(429);
    }

    /** depth번째 회원으로 들어가 체인 안에서 다음 회원으로 다시 들어간다 (응답은 안쪽부터 쌓인다) */
    private void nested(int depth, List<MockHttpServletResponse> responses) throws Exception {
        login(depth);
        MockHttpServletResponse response = run(upload(), (req, res) -> {
            if (depth <= PhotoUploadFilter.RECEIVE_SLOTS) {
                nested(depth + 1, responses);
            }
        });
        responses.add(response);
    }

    private MockHttpServletResponse run(MockHttpServletRequest request, ThrowingChain chain) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain filterChain = (req, res) -> {
            try {
                chain.doFilter(req, res);
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        };
        filter.doFilter(request, response, filterChain);
        return response;
    }

    private void login(long userId) {
        SceneAuthentication user = mock(SceneAuthentication.class);
        when(user.userId()).thenReturn(userId);
        SecurityContextHolder.getContext().setAuthentication(user);
        when(photos.countByOwnerUserIdAndCreatedAtAfter(anyLong(), any())).thenReturn(0L);
    }

    private static MockHttpServletRequest upload() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/photos");
        request.setContentType("multipart/form-data; boundary=x");
        return request;
    }

    @FunctionalInterface
    interface ThrowingChain {
        void doFilter(jakarta.servlet.ServletRequest request, jakarta.servlet.ServletResponse response)
                throws Exception;
    }
}
