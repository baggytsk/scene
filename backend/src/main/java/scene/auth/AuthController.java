package scene.auth;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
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
 * 토큰 재발급 · 로그아웃 · 앱 소셜 로그인 코드 교환. Access 토큰을 읽지 않는 경로다 (만료된 뒤에 부른다).
 *
 * <p>Refresh 토큰은 웹 = 쿠키, 앱 = 본문. 본문에 있으면 본문만 본다.
 * 응답도 같은 방식: 웹은 Set-Cookie와 만료 시각만, 앱은 본문에 토큰 (앱 응답에는 Set-Cookie를 보내지 않는다).
 */
@RestController
@RequestMapping("/auth")
class AuthController {

    private final LoginSessionService sessions;
    private final SocialLoginService socialLogin;
    private final Clock clock;

    AuthController(LoginSessionService sessions, SocialLoginService socialLogin, Clock clock) {
        this.sessions = sessions;
        this.socialLogin = socialLogin;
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

    /** 언제나 204 (토큰이 있었는지 알려 주지 않는다). 쿠키로 왔으면 인증 쿠키를 지운다 (탈퇴 본인 확인도: 다음 사람이 쓰지 못하게) */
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
                .header(HttpHeaders.SET_COOKIE, AuthCookies.clearWithdrawal().toString())
                .build();
    }

    /**
     * 앱 소셜 로그인의 마지막 단계: 콜백이 앱 주소로 준 일회용 코드 + 앱이 처음 만든 PKCE verifier.
     * 가입한 회원이면 토큰, 처음 온 사람이면 가입 토큰. 코드는 맞든 틀리든 한 번 쓰면 없어진다.
     */
    @PostMapping("/app/exchange")
    @ApiResponse(responseCode = "200", description = "회원이면 토큰, 처음 온 사람이면 가입 토큰 (signupToken이 있는지로 가른다)",
            content = @Content(schema = @Schema(oneOf = {TokenResponse.class, SignupResponse.class})))
    ResponseEntity<?> exchange(@RequestBody ExchangeRequest body) {
        if (body.code() == null || body.codeVerifier() == null) {
            throw new SceneException(ErrorCode.UNAUTHORIZED);
        }
        return appResponse(socialLogin.exchange(body.code(), body.codeVerifier(),
                Boolean.TRUE.equals(body.choosesWithdrawal())));
    }

    /** 앱 소셜 로그인의 응답 (카카오 코드 교환 · 애플 ID 토큰이 같은 모양) */
    static ResponseEntity<?> appResponse(SocialLoginService.Outcome outcome) {
        return switch (outcome) {
            case SocialLoginService.Outcome.LoggedIn loggedIn -> ResponseEntity.ok(
                    TokenResponse.forApp(loggedIn.tokens(), loggedIn.withdrawalCanceled()));
            case SocialLoginService.Outcome.Signup signup -> ResponseEntity.ok(
                    new SignupResponse(signup.signupToken().token(), signup.signupToken().expiresAt()));
            case SocialLoginService.Outcome.Rejected rejected -> throw new SceneException(ErrorCode.UNAUTHORIZED);
        };
    }

    /** @param choosesWithdrawal 탈퇴 취소를 고르는 화면이 있는 앱인가 (빌드 8부터 늘 참) */
    record ExchangeRequest(@Nullable String code, @Nullable String codeVerifier, @Nullable Boolean choosesWithdrawal) {
    }

    /** 가입 화면으로: 이 토큰을 가입 API에 함께 보낸다 */
    record SignupResponse(String signupToken, Instant signupTokenExpiresAt) {
    }

    /** 앱이 보내는 본문 */
    record RefreshRequest(@Nullable String refreshToken) {
    }

    /**
     * 웹은 토큰 없이 만료 시각만 (토큰은 httpOnly 쿠키에).
     *
     * @param withdrawalCanceled 옛 앱만: 이 로그인으로 탈퇴 신청이 취소됐을 때 참, 아니면 없음
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record TokenResponse(@Nullable String accessToken, Instant accessTokenExpiresAt, @Nullable String refreshToken,
            Instant refreshTokenExpiresAt, @Nullable Boolean withdrawalCanceled) {

        static TokenResponse forApp(LoginSessionService.Tokens tokens) {
            return forApp(tokens, false);
        }

        static TokenResponse forApp(LoginSessionService.Tokens tokens, boolean withdrawalCanceled) {
            return new TokenResponse(tokens.accessToken(), tokens.accessTokenExpiresAt(), tokens.refreshToken(),
                    tokens.refreshTokenExpiresAt(), withdrawalCanceled ? true : null);
        }

        static TokenResponse forWeb(LoginSessionService.Tokens tokens) {
            return new TokenResponse(null, tokens.accessTokenExpiresAt(), null, tokens.refreshTokenExpiresAt(), null);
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
