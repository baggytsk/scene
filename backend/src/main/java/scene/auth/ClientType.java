package scene.auth;

/**
 * 로그인한 클라이언트 종류. 로그인할 때 정하고 바뀌지 않는다.
 * 웹은 토큰을 httpOnly 쿠키로, 앱은 응답 본문으로 받는다 (ADR-008).
 */
public enum ClientType {
    WEB,
    APP
}
