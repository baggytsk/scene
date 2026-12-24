package scene.auth;

import java.net.URI;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;

/**
 * 소셜 로그인이 끝난 뒤 보낼 주소. 받는 값은 경로뿐이고 주소의 앞부분(웹 주소 · 앱 주소)은 설정에서만 온다.
 * 그래서 {@code ?redirect=}로 다른 사이트를 넣어도 우리 웹 밖으로 나가지 않는다 (열린 리다이렉트 방지).
 */
@Component
class LoginRedirects {

    static final String FAILED = "LOGIN_FAILED";
    static final String WITHDRAWAL_CANCELED = "withdrawalCanceled";

    /** {@code /}로 시작하고 두 번째 글자가 {@code /}가 아닌 경로. 역슬래시 · 공백 · 제어 문자 · {@code #} 없음 */
    private static final Pattern SAFE_PATH = Pattern.compile("/(?![/\\\\])[A-Za-z0-9\\-._~!$&'()*+,;=:@/%?]{0,511}");

    private final AuthProperties properties;

    LoginRedirects(AuthProperties properties) {
        this.properties = properties;
    }

    /** 받은 돌아갈 경로가 안전하면 그대로, 아니면 없음(홈) */
    static @Nullable String safePath(@Nullable String path) {
        return path != null && SAFE_PATH.matcher(path).matches() ? path : null;
    }

    boolean webConfigured() {
        return properties.webUrl() != null && !properties.webUrl().isBlank();
    }

    /** 탈퇴가 취소된 로그인이면 웹이 알려 줄 수 있게 표시를 붙인다 */
    URI web(@Nullable String path, boolean withdrawalCanceled) {
        String to = path == null ? "/" : path;
        if (withdrawalCanceled) {
            to += (to.contains("?") ? "&" : "?") + WITHDRAWAL_CANCELED + "=1";
        }
        return URI.create(webUrl() + to);
    }

    URI webSignup() {
        return URI.create(webUrl() + "/signup");
    }

    URI webFailed() {
        return URI.create(webUrl() + "/login?error=" + FAILED);
    }

    URI app(String code) {
        return UriComponentsBuilder.fromUriString(properties.appRedirectUri()).queryParam("code", code).build().toUri();
    }

    URI appFailed() {
        return UriComponentsBuilder.fromUriString(properties.appRedirectUri()).queryParam("error", FAILED).build()
                .toUri();
    }

    private String webUrl() {
        if (!webConfigured()) {
            throw new SceneException(ErrorCode.SERVICE_UNAVAILABLE);
        }
        return properties.webUrl();
    }
}
