package scene.auth.google;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 구글 로그인 설정 (`scene.google-login.*`). 셋 다 있어야 켜진다. 키를 비우는 것이 끄는 스위치다.
 * 행사 시트를 읽는 {@code scene.google.*}(서비스 계정)과는 다른 키다.
 *
 * @param clientId OAuth 클라이언트 ID (웹 애플리케이션)
 * @param clientSecret 그 클라이언트의 보안 비밀번호. 환경 변수로만
 * @param redirectUri 구글 콘솔에 등록한 서버 콜백 주소 ({@code …/auth/google/callback})
 */
@ConfigurationProperties("scene.google-login")
public record GoogleLoginProperties(@Nullable String clientId, @Nullable String clientSecret,
        @Nullable String redirectUri) {

    public boolean configured() {
        return notBlank(clientId) && notBlank(clientSecret) && notBlank(redirectUri);
    }

    private static boolean notBlank(@Nullable String value) {
        return value != null && !value.isBlank();
    }
}
