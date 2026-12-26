package scene.auth.kakao;

/** 카카오와 주고받는 부분. 테스트는 가짜로 바꾼다 */
public interface KakaoClient {

    /**
     * 사용자를 보낼 카카오 인가 주소 (state · PKCE challenge 포함)
     *
     * @param reauthenticate 카카오에 로그인돼 있어도 다시 로그인하게 한다 (탈퇴 본인 확인)
     */
    String authorizeUrl(String state, String codeChallenge, boolean reauthenticate);

    /**
     * 인가 코드를 카카오 토큰으로 바꾸고 카카오 회원번호를 읽는다. 카카오 토큰은 여기서 버린다 (저장하지 않음).
     *
     * @throws KakaoLoginException 카카오가 거절하거나 응답이 이상하면
     */
    String fetchUserId(String code, String codeVerifier);

    /**
     * 이 회원과 우리 앱의 연결을 끊는다 (탈퇴 완료). 이미 끊긴 회원이면 성공으로 본다.
     *
     * @throws KakaoLoginException 끊지 못했으면 (다음 날 다시)
     */
    void unlink(String kakaoUserId);
}
