package scene.auth;

/** 브라우저를 다녀오는 소셜 로그인 제공자와 주고받는 부분 */
public interface SocialLoginClient {

    /** 키와 콜백 주소가 다 있나. 없으면 그 제공자의 경로만 503 */
    boolean configured();

    /**
     * 사용자를 보낼 인가 주소 (state · PKCE challenge 포함)
     *
     * @param reauthenticate 이미 로그인돼 있어도 사람이 다시 확인하게 한다 (탈퇴 본인 확인)
     */
    String authorizeUrl(String state, String codeChallenge, boolean reauthenticate);

    /**
     * 인가 코드를 토큰으로 바꾸고 회원 번호를 읽는다. 토큰은 여기서 버린다 (저장하지 않음).
     *
     * @throws SocialLoginException 제공자가 거절하거나 응답이 이상하면
     */
    String fetchUserId(String code, String codeVerifier);
}
