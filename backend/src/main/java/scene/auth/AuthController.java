package scene.auth;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.AuthCookies;

/**
 * 토큰 재발급 · 로그아웃. Access 토큰을 읽지 않는 경로다 (만료된 뒤에 부른다).
 *
 * <p>Refresh 토큰은 웹 = 쿠키, 앱 = 본문. 본문에 있으면 본문만 본다.
 * 응답도 같은 방식: 웹은 Set-Cookie와 만료 시각만, 앱은 본문에 토큰 (앱 응답에는 Set-Cookie를 보내지 않는다).
 */
@RestController
@RequestMapping("/auth")
class AuthController {

    private final LoginSessionService sessions;
    private final Clock clock;

    AuthController(LoginSessionService sessions, Clock clock) {
        this.sessions = sessions;
        this.clock = clock;
    }

    @PostMapping("/refresh")
    ResponseEntity<TokenResponse> refresh(@RequestBody(required = false) @Nullable RefreshRequest body,
            @CookieValue(name = AuthCookies.REFRESH, required = false) @Nullable String cookie) {
        Sent sent = Sent.of(body, cookie);
        if (sent == null) {
            throw new SceneException(ErrorCode.UNAUTHORIZED);
        }
        // 거절 · 재사용 감지는 서비스 트랜잭션이 커밋된 뒤 여기서 401로 바꾼다
        if (!(sessions.refresh(sent.token(), sent.client()) instanceof LoginSessionService.RefreshResult.Rotated rotated)) {
            throw new SceneException(ErrorCode.UNAUTHORIZED);
        }
        LoginSessionService.Tokens tokens = rotated.tokens();
        if (rotated.client() == ClientType.APP) {
            return ResponseEntity.ok(TokenResponse.forApp(tokens));
        }
        Duration cookieAge = Duration.between(clock.instant(), tokens.refreshTokenExpiresAt());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, AuthCookies.access(tokens.accessToken(), cookieAge).toString())
                .header(HttpHeaders.SET_COOKIE, AuthCookies.refresh(tokens.refreshToken(), cookieAge).toString())
                .body(TokenResponse.forWeb(tokens));
    }

    /** 언제나 204 (토큰이 있었는지 알려 주지 않는다). 쿠키로 왔으면 두 쿠키를 지운다 */
    @PostMapping("/logout")
    ResponseEntity<Void> logout(@RequestBody(required = false) @Nullable RefreshRequest body,
            @CookieValue(name = AuthCookies.REFRESH, required = false) @Nullable String cookie) {
        Sent sent = Sent.of(body, cookie);
        if (sent != null) {
            sessions.logout(sent.token(), sent.client());
        }
        if (sent == null || sent.client() == ClientType.APP) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, AuthCookies.clearAccess().toString())
                .header(HttpHeaders.SET_COOKIE, AuthCookies.clearRefresh().toString())
                .build();
    }

    /** 앱이 보내는 본문 */
    record RefreshRequest(@Nullable String refreshToken) {
    }

    /** 웹은 토큰 없이 만료 시각만 (토큰은 httpOnly 쿠키에) */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record TokenResponse(@Nullable String accessToken, Instant accessTokenExpiresAt, @Nullable String refreshToken,
            Instant refreshTokenExpiresAt) {

        static TokenResponse forApp(LoginSessionService.Tokens tokens) {
            return new TokenResponse(tokens.accessToken(), tokens.accessTokenExpiresAt(), tokens.refreshToken(),
                    tokens.refreshTokenExpiresAt());
        }

        static TokenResponse forWeb(LoginSessionService.Tokens tokens) {
            return new TokenResponse(null, tokens.accessTokenExpiresAt(), null, tokens.refreshTokenExpiresAt());
        }
    }

    private record Sent(String token, ClientType client) {

        static @Nullable Sent of(@Nullable RefreshRequest body, @Nullable String cookie) {
            if (body != null && body.refreshToken() != null && !body.refreshToken().isEmpty()) {
                return new Sent(body.refreshToken(), ClientType.APP);
            }
            if (cookie != null && !cookie.isEmpty()) {
                return new Sent(cookie, ClientType.WEB);
            }
            return null;
        }
    }
}
