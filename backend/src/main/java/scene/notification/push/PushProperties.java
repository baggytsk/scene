package scene.notification.push;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 푸시 설정 (`scene.push.*`).
 *
 * @param expoEnabled 켜면 Expo Push 서비스로 보낸다. 끄면 로그만 남긴다 (local 기본)
 * @param expoAccessToken Expo '강화 보안' 접근 토큰. 켜 두면 우리 서버만 보낼 수 있다. 환경 변수로만
 */
@ConfigurationProperties("scene.push")
public record PushProperties(boolean expoEnabled, @Nullable String expoAccessToken) {
}
