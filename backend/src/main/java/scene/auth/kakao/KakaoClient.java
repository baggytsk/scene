package scene.auth.kakao;

import scene.auth.SocialLoginClient;

/** 카카오와 주고받는 부분. 테스트는 가짜로 바꾼다 */
public interface KakaoClient extends SocialLoginClient {

    /**
     * 이 회원과 우리 앱의 연결을 끊는다 (탈퇴 완료). 이미 끊긴 회원이면 성공으로 본다.
     *
     * @throws KakaoLoginException 끊지 못했으면 (다음 날 다시)
     */
    void unlink(String kakaoUserId);
}
