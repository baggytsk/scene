package scene.auth.apple;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 애플 로그인 설정 (`scene.apple.*`). 로그인에는 비밀값이 없다(ID 토큰은 애플 공개 키로 검증).
 * 탈퇴할 때 연결을 끊는 데만 비밀 키를 쓴다.
 *
 * @param clientIds 받아 줄 앱 ID (ID 토큰의 {@code aud}). 비면 애플 경로만 503. 끊을 때는 첫 번째 것
 * @param teamId 애플 개발자 팀 ID
 * @param keyId Sign in with Apple 비밀 키의 번호
 * @param privateKey 그 비밀 키 (.p8 파일에서 앞뒤 줄을 뺀 Base64 한 줄). 운영은 환경 변수로만
 */
@ConfigurationProperties("scene.apple")
public record AppleProperties(@Nullable List<String> clientIds, @Nullable String teamId, @Nullable String keyId,
        @Nullable String privateKey) {

    public AppleProperties {
        clientIds = clientIds == null ? List.of() : clientIds.stream().filter(id -> !id.isBlank()).toList();
    }

    public boolean configured() {
        return !clientIds.isEmpty();
    }

    /** 탈퇴 때 연결 끊기까지 할 수 있나 (local은 비어 있어도 된다) */
    public boolean canRevoke() {
        return configured() && notBlank(teamId) && notBlank(keyId) && notBlank(privateKey);
    }

    private static boolean notBlank(@Nullable String value) {
        return value != null && !value.isBlank();
    }
}
