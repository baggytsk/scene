package scene.auth.kakao;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 카카오 로그인 설정 (`scene.kakao.*`). 셋 다 있어야 카카오 경로가 열린다 (없으면 503, 서버는 뜬다).
 *
 * @param clientId REST API 키
 * @param clientSecret 카카오 콘솔에서 켠 Client Secret. 운영은 환경 변수로만
 * @param redirectUri 카카오 콘솔에 등록한 서버 콜백 주소 ({@code …/auth/kakao/callback})
 */
@ConfigurationProperties("scene.kakao")
public record KakaoProperties(@Nullable String clientId, @Nullable String clientSecret, @Nullable String redirectUri) {

    public boolean configured() {
        return notBlank(clientId) && notBlank(clientSecret) && notBlank(redirectUri);
    }

    private static boolean notBlank(@Nullable String value) {
        return value != null && !value.isBlank();
    }
}
