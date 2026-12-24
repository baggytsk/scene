package scene.photo;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import scene.common.error.ErrorCode;
import scene.common.error.ProblemWriter;
import scene.common.security.SceneAuthentication;

/**
 * 업로드 본문을 읽기 <b>전에</b> 막는다. 본문은 메모리로 받으므로(원본이 디스크에 남지 않게) 받는 수를 묶어야 한다.
 * Security 체인의 인가 필터 뒤에 둔다 → 비로그인 401 · 정지 403은 먼저 나가고, 여기 오는 요청은 활동 회원이다.
 *
 * <p>차례: 크기(Content-Length) 413 → 한 사람 동시 1장 429 → 한 사람 24시간 50장(서비스 관리자 200장) 429 → 받기 자리 503.
 * {@code /photos} 밖으로 오는 multipart는 415 (전역 multipart 설정으로 다른 API가 큰 본문을 받지 않게).
 * 빈이 아니라 체인을 만들 때 {@code new}로 한 번 만든다 (서블릿 필터로 두 번 등록되지 않게).
 */
public final class PhotoUploadFilter extends OncePerRequestFilter {

    /** multipart 한도(`max-request-size`)와 같다 */
    static final long MAX_REQUEST_BYTES = 11L * 1024 * 1024;
    static final int DAILY_LIMIT = 50;
    /** 서비스 관리자: 행사 일괄 등록이 포스터를 한 번에 올린다 */
    static final int ADMIN_DAILY_LIMIT = 200;
    /** 동시에 본문을 받는 요청 수. 메모리 최대 6 × 11MB */
    static final int RECEIVE_SLOTS = 6;

    private static final RequestMatcher UPLOAD =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/photos");

    private final PhotoRepository photos;
    private final ProblemWriter problemWriter;
    private final Clock clock;
    private final Set<Long> uploading = ConcurrentHashMap.newKeySet();
    private final Semaphore receiving = new Semaphore(RECEIVE_SLOTS);

    public PhotoUploadFilter(PhotoRepository photos, ProblemWriter problemWriter, Clock clock) {
        this.photos = photos;
        this.problemWriter = problemWriter;
        this.clock = clock;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !UPLOAD.matches(request) && !isMultipart(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!UPLOAD.matches(request)) {
            problemWriter.write(request, response, ErrorCode.UNSUPPORTED_MEDIA_TYPE);
            return;
        }
        // 길이가 없으면(chunked) 통과: multipart 한도가 읽으면서 막는다
        if (request.getContentLengthLong() > MAX_REQUEST_BYTES) {
            problemWriter.write(request, response, ErrorCode.PHOTO_TOO_LARGE);
            return;
        }
        if (!(SecurityContextHolder.getContext().getAuthentication() instanceof SceneAuthentication user)) {
            problemWriter.write(request, response, ErrorCode.UNAUTHORIZED);
            return;
        }
        long userId = user.userId();
        if (!uploading.add(userId)) {
            problemWriter.write(request, response, ErrorCode.TOO_MANY_REQUESTS);
            return;
        }
        try {
            // 한 사람 잠금 안에서 세므로 동시 요청으로 한도를 넘지 않는다
            long recent = photos.countByOwnerUserIdAndCreatedAtAfter(userId,
                    clock.instant().minus(PhotoService.USE_WINDOW));
            if (recent >= (user.serviceAdmin() ? ADMIN_DAILY_LIMIT : DAILY_LIMIT)) {
                problemWriter.write(request, response, ErrorCode.TOO_MANY_REQUESTS);
                return;
            }
            if (!receiving.tryAcquire()) {
                problemWriter.write(request, response, ErrorCode.SERVICE_UNAVAILABLE);
                return;
            }
            try {
                chain.doFilter(request, response);
            } finally {
                receiving.release();
            }
        } finally {
            uploading.remove(userId);
        }
    }

    /** 테스트용: 지금 비어 있는 받기 자리 */
    int availableReceiveSlots() {
        return receiving.availablePermits();
    }

    private static boolean isMultipart(HttpServletRequest request) {
        String type = request.getContentType();
        return type != null && type.toLowerCase(Locale.ROOT).startsWith("multipart/");
    }
}
