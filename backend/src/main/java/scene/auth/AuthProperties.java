package scene.auth;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 토큰 서명 · 로그인 뒤 이동 주소 설정.
 *
 * @param tokenSecret Access 토큰 HS256 키 (Base64, 32바이트 이상). 운영은 환경 변수로만 넣는다
 * @param generateDevSecret 키가 비어 있으면 시작할 때마다 무작위 키를 만든다. local 프로필 전용 (재시작하면 로그인이 풀린다)
 * @param webUrl 웹 앱 주소 (소셜 로그인이 끝나면 이리로 보낸다). 끝에 / 없이
 * @param appRedirectUri 앱이 받는 주소. 기본 {@code scene://auth}
 */
@ConfigurationProperties("scene.auth")
public record AuthProperties(@Nullable String tokenSecret, boolean generateDevSecret, @Nullable String webUrl,
        String appRedirectUri) {

    public AuthProperties {
        if (appRedirectUri == null || appRedirectUri.isBlank()) {
            appRedirectUri = "scene://auth";
        }
        if (webUrl != null && webUrl.endsWith("/")) {
            webUrl = webUrl.substring(0, webUrl.length() - 1);
        }
    }
}
