package scene.auth.kakao;

import scene.auth.SocialLoginException;

/** 카카오 토큰 교환 · 회원 조회 · 연결 끊기 실패. 사용자에게는 이유를 보이지 않고 로그에만 남긴다 */
public class KakaoLoginException extends SocialLoginException {

    public KakaoLoginException(String message) {
        super(message, null);
    }

    public KakaoLoginException(String message, Throwable cause) {
        super(message, cause);
    }
}
