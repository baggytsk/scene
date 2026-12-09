package scene.common.security;

/**
 * 웹 전용 인증 쿠키 이름. 앱은 쿠키를 쓰지 않고 헤더 · 본문만 쓴다.
 * 굽는 곳(Path · Max-Age)은 로그인 API에서 정한다.
 */
public final class AuthCookies {

    public static final String ACCESS = "scene_access";
    public static final String REFRESH = "scene_refresh";

    private AuthCookies() {
    }
}
