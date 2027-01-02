package scene.auth;

import org.jspecify.annotations.Nullable;

/** 제공자 토큰 교환 · 회원 조회 실패. 사용자에게는 이유를 보이지 않고 로그에만 남긴다 */
public class SocialLoginException extends RuntimeException {

    public SocialLoginException(String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
