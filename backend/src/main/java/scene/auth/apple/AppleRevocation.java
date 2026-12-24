package scene.auth.apple;

import java.util.List;

/** 탈퇴할 때 애플 계정과의 연결을 끊는다. 테스트는 가짜로 바꾼다 */
public interface AppleRevocation {

    /**
     * 방금 받은 인가 코드를 토큰으로 바꿔, 그 토큰의 주인이 이 회원이 맞으면 회수한다. 토큰은 저장하지 않는다.
     * 실패해도 예외를 던지지 않는다 (탈퇴는 그대로 간다).
     *
     * @param appleUserIds 이 회원의 애플 사용자 ID
     * @return 연결을 끊었나
     */
    boolean revoke(String authorizationCode, List<String> appleUserIds);
}
