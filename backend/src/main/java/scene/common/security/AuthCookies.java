package scene.common.security;

import java.time.Duration;
import org.springframework.http.ResponseCookie;

/**
 * 웹 전용 인증 쿠키. 앱은 쿠키를 쓰지 않고 헤더 · 본문만 쓴다 (앱 응답에는 Set-Cookie를 보내지 않는다).
 * 굽기와 지우기가 같은 이름 · Path를 써야 지워지므로 이 클래스 한 곳에서만 만든다.
 *
 * <ul>
 *   <li>둘 다 HttpOnly · Secure · SameSite=Lax (ADR-008).</li>
 *   <li>Access의 Max-Age는 JWT 만료(30분)가 아니라 Refresh 남은 수명이다. 쿠키가 먼저 사라지면 웹은 만료 토큰을
 *       보내지 못해 TOKEN_EXPIRED(refresh하라는 신호)를 받지 못한다. 만료 판단은 JWT exp가 한다.</li>
 *   <li>Refresh는 Path=/auth: refresh와 로그아웃에만 실린다.</li>
 *   <li>OAuth 상태({@code scene_oauth})는 소셜 로그인 콜백에만, 10분. 콜백이 바로 지운다.</li>
 *   <li>가입 토큰({@code scene_signup})은 가입 API(/auth/signup)에만, 10분.</li>
 *   <li>탈퇴 본인 확인({@code scene_withdrawal})은 탈퇴 신청(/me/withdrawal)에만, 5분.</li>
 * </ul>
 */
public final class AuthCookies {

    public static final String ACCESS = "scene_access";
    public static final String REFRESH = "scene_refresh";
    public static final String OAUTH = "scene_oauth";
    public static final String SIGNUP = "scene_signup";
    public static final String WITHDRAWAL = "scene_withdrawal";

    private static final String ACCESS_PATH = "/";
    private static final String REFRESH_PATH = "/auth";
    private static final String SIGNUP_PATH = "/auth/signup";
    private static final String WITHDRAWAL_PATH = "/me/withdrawal";

    private AuthCookies() {
    }

    public static ResponseCookie access(String token, Duration maxAge) {
        return cookie(ACCESS, token, ACCESS_PATH, maxAge);
    }

    public static ResponseCookie refresh(String token, Duration maxAge) {
        return cookie(REFRESH, token, REFRESH_PATH, maxAge);
    }

    public static ResponseCookie clearAccess() {
        return cookie(ACCESS, "", ACCESS_PATH, Duration.ZERO);
    }

    public static ResponseCookie clearRefresh() {
        return cookie(REFRESH, "", REFRESH_PATH, Duration.ZERO);
    }

    /** {@code path}는 제공자별 콜백 경로 (예: /auth/kakao/callback) */
    public static ResponseCookie oauth(String value, String path, Duration maxAge) {
        return cookie(OAUTH, value, path, maxAge);
    }

    public static ResponseCookie clearOauth(String path) {
        return cookie(OAUTH, "", path, Duration.ZERO);
    }

    public static ResponseCookie signup(String token, Duration maxAge) {
        return cookie(SIGNUP, token, SIGNUP_PATH, maxAge);
    }

    public static ResponseCookie clearSignup() {
        return cookie(SIGNUP, "", SIGNUP_PATH, Duration.ZERO);
    }

    public static ResponseCookie withdrawal(String token, Duration maxAge) {
        return cookie(WITHDRAWAL, token, WITHDRAWAL_PATH, maxAge);
    }

    public static ResponseCookie clearWithdrawal() {
        return cookie(WITHDRAWAL, "", WITHDRAWAL_PATH, Duration.ZERO);
    }

    private static ResponseCookie cookie(String name, String value, String path, Duration maxAge) {
        return ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(true)
                .sameSite("Lax")
                .path(path)
                .maxAge(maxAge)
                .build();
    }
}
