package scene.common.error;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import scene.common.security.DenialCodes;
import scene.common.web.RequestIdFilter;

/**
 * 컨트롤러까지 온 요청의 모든 에러를 RFC 9457 + `code` + `requestId`로 낸다.
 *
 * <p>{@link ResponseEntityExceptionHandler}를 상속해 Spring MVC 기본 예외(깨진 JSON · 405 · 415 · 없는 경로)도
 * 같은 모양으로 나온다. 필터 · 서블릿 단계 에러는 여기를 지나지 않고 {@link SceneErrorController}로 간다.
 *
 * <p>트랜잭션은 서비스에서 끝나므로 여기는 트랜잭션 밖이다. 제약 위반도 여기서 code로 바꾼다
 * (위반 뒤 트랜잭션은 못 쓰므로 서비스 안에서 잡아 다시 시도하지 않는다).
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(SceneException.class)
    ResponseEntity<ProblemDetail> handleScene(SceneException ex, HttpServletRequest request) {
        ErrorCode code = ex.errorCode();
        if (code.status().is5xxServerError()) {
            log.error("서버 에러 {}", code, ex);
        } else {
            log.debug("요청 거부 {}", code);
        }
        ProblemDetail problem = Problems.of(code, request);
        ex.properties().forEach(problem::setProperty);
        return respond(problem);
    }

    /**
     * 메서드 검사(@PreAuthorize 등)의 거부. 필터 단계 거부와 같은 함수로 code를 정한다.
     * 이 처리가 없으면 아래 Exception 처리에 걸려 500이 된다.
     */
    @ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
    ResponseEntity<ProblemDetail> handleDenied(RuntimeException ex, HttpServletRequest request) {
        ErrorCode code = DenialCodes.forCurrentUser();
        log.info("메서드 검사 거부 {} {} {}", code, request.getRequestURI(), DenialCodes.describeCurrentUser());
        return respond(Problems.of(code, request));
    }

    /** 위에서 처리하지 않은 모든 예외. 제약 위반이면 표의 code, 아니면 500 (원래 메시지는 로그에만) */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> handleUnexpected(Exception ex, HttpServletRequest request) {
        ErrorCode code = ConstraintErrorCodes.find(ex)
                .map(violation -> violation.errorCode().map(mapped -> {
                    log.info("제약 위반 {} → {}", violation.constraint(), mapped);
                    return mapped;
                }).orElseGet(() -> {
                    log.error("표에 없는 제약 위반 {} ({})", violation.constraint(), violation.sqlState(), ex);
                    return ErrorCode.INTERNAL_ERROR;
                }))
                .orElseGet(() -> {
                    log.error("예상 못 한 예외", ex);
                    return ErrorCode.INTERNAL_ERROR;
                });
        return respond(Problems.of(code, request));
    }

    /**
     * multipart 한도(파일 10MB · 요청 11MB) 초과. 지금 multipart를 받는 곳은 사진뿐이라 사진 code로 낸다.
     * 상태별 code({@link ErrorCode#forStatus})는 413을 일반 code로 두어 다른 API의 413이 사진 code가 되지 않게.
     */
    @Override
    protected ResponseEntity<Object> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ErrorCode code = ErrorCode.PHOTO_TOO_LARGE;
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(code.status(), code.message());
        problem.setProperty(Problems.CODE, code.name());
        log.debug("요청 거부 {}", code);
        return handleExceptionInternal(ex, problem, new HttpHeaders(), code.status(), request);
    }

    /** 본문 @Valid 실패 */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<Map<String, String>> errors = new ArrayList<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            errors.add(fieldError(error.getField(), error.getDefaultMessage()));
        }
        ex.getBindingResult().getGlobalErrors()
                .forEach(error -> errors.add(fieldError(error.getObjectName(), error.getDefaultMessage())));
        return validationFailed(errors, request);
    }

    /** 경로 · 쿼리 값 검증 실패 (메서드 매개변수에 붙은 제약) */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (status.is5xxServerError()) {
            // 반환값 검증 실패는 서버 버그
            return super.handleHandlerMethodValidationException(ex, headers, status, request);
        }
        List<Map<String, String>> errors = new ArrayList<>();
        ex.getParameterValidationResults().forEach(result -> {
            String field = result.getMethodParameter().getParameterName();
            result.getResolvableErrors()
                    .forEach(error -> errors.add(fieldError(field, error.getDefaultMessage())));
        });
        return validationFailed(errors, request);
    }

    /**
     * 부모 클래스가 만든 모든 응답이 여기를 지난다. 부모의 ProblemDetail에는 `code` · `requestId`가 없어서 채운다.
     * 문구도 우리 기본 문구로 바꾼다 (본문 파싱 실패 문구에 클래스 이름이 들어 있을 수 있다).
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, @Nullable Object body,
            HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        ProblemDetail problem = body instanceof ProblemDetail pd ? pd : ProblemDetail.forStatus(statusCode);
        Map<String, Object> properties = problem.getProperties();
        if (properties == null || !properties.containsKey(Problems.CODE)) {
            ErrorCode code = ErrorCode.forStatus(statusCode.value());
            problem.setDetail(code.message());
            problem.setProperty(Problems.CODE, code.name());
            if (statusCode.is5xxServerError()) {
                log.error("서버 에러 {}", code, ex);
            } else {
                log.debug("요청 거부 {}: {}", code, ex.getMessage());
            }
        }
        problem.setProperty(Problems.REQUEST_ID, requestId(request));
        // 예외가 준 헤더(예: 405의 Allow)는 읽기 전용일 수 있어 복사본에 쓴다
        HttpHeaders writable = HttpHeaders.copyOf(headers);
        writable.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        return super.handleExceptionInternal(ex, problem, writable, statusCode, request);
    }

    private ResponseEntity<Object> validationFailed(List<Map<String, String>> errors, WebRequest request) {
        ErrorCode code = ErrorCode.VALIDATION_FAILED;
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(code.status(), code.message());
        problem.setProperty(Problems.CODE, code.name());
        problem.setProperty("errors", errors);
        HttpHeaders headers = new HttpHeaders();
        return handleExceptionInternal(new IllegalArgumentException(code.name()), problem, headers,
                code.status(), request);
    }

    private static Map<String, String> fieldError(String field, @Nullable String reason) {
        return Map.of("field", field, "reason", reason == null ? "" : reason);
    }

    private static @Nullable String requestId(WebRequest request) {
        if (request instanceof NativeWebRequest nativeRequest) {
            HttpServletRequest servletRequest = nativeRequest.getNativeRequest(HttpServletRequest.class);
            if (servletRequest != null) {
                return RequestIdFilter.currentId(servletRequest);
            }
        }
        return null;
    }

    private static ResponseEntity<ProblemDetail> respond(ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }
}
