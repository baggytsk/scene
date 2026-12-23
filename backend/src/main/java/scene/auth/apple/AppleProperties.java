package scene.auth.apple;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 애플 로그인 설정 (`scene.apple.*`). 비밀값이 없다: ID 토큰은 애플 공개 키로 검증한다.
 *
 * @param clientIds 받아 줄 앱 ID (ID 토큰의 {@code aud}). 비면 애플 경로만 503
 */
@ConfigurationProperties("scene.apple")
public record AppleProperties(@Nullable List<String> clientIds) {

    public AppleProperties {
        clientIds = clientIds == null ? List.of() : clientIds.stream().filter(id -> !id.isBlank()).toList();
    }

    public boolean configured() {
        return !clientIds.isEmpty();
    }
}
