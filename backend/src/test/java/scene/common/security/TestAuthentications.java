package scene.common.security;

import java.util.UUID;
import scene.user.UserStatus;

/** 필터를 거치지 않는 테스트(서비스 메서드 보안)에서 회원 상태 필터가 넣는 것과 같은 인증을 만든다 */
public final class TestAuthentications {

    private TestAuthentications() {
    }

    public static SceneAuthentication of(long userId, UUID userPublicId, UserStatus status) {
        return new SceneAuthentication(userId, userPublicId, status, 0L, false);
    }
}
