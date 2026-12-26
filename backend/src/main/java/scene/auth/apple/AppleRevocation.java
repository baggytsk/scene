package scene.auth.apple;

/**
 * 탈퇴할 때의 애플: 본인 확인과 연결 끊기. 인가 코드는 한 번만 바꿀 수 있으므로 두 단계가 같은 토큰을 이어 쓴다.
 * 테스트는 가짜로 바꾼다
 */
public interface AppleRevocation {

    /**
     * 방금 받은 인가 코드를 바꿔 누구인지 확인한다. 아직 아무것도 끊지 않는다.
     *
     * @throws AppleLoginException 코드가 틀렸거나 이미 쓴 것이면 거절, 애플이 답하지 않거나 우리 키 탓이면 {@code unavailable}
     */
    Confirmed confirm(String authorizationCode);

    /**
     * 확인한 사람과 우리 앱의 연결을 끊는다. 실패해도 예외를 던지지 않는다 (탈퇴는 그대로 간다).
     *
     * @return 연결을 끊었나
     */
    boolean disconnect(Confirmed confirmed);

    /** 이 요청 안에서만 들고 있는다. 저장하거나 기록에 남기지 않는다 */
    record Confirmed(String appleUserId, String refreshToken) {

        @Override
        public String toString() {
            return "Confirmed[]";
        }
    }
}
