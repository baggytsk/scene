package scene.auth;

import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import scene.auth.apple.AppleIdentityTokens;
import scene.auth.apple.AppleLoginException;
import scene.auth.apple.AppleProperties;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.user.LoginProvider;

/**
 * 애플 로그인 (iOS 앱). 앱이 아이폰의 애플 로그인 창에서 받은 ID 토큰을 보내면 검증하고 바로 로그인시킨다.
 * 브라우저를 거치지 않아 상태 쿠키 · 일회용 코드가 없다. 응답은 {@code POST /auth/app/exchange}와 같다.
 *
 * <p>앱은 무작위 값을 만들어 그 SHA-256(base64url)만 애플에 넘기고, 서버에는 원래 값을 보낸다.
 * 토큰만 새어 나가면 원래 값을 몰라 못 쓰고, 둘 다 새어도 한 번 쓴 값은 다시 못 쓴다.
 * 애플 토큰은 저장하지 않는다. 탈퇴 때 회수할 토큰은 그때 다시 확인받아 얻는다.
 */
@RestController
class AppleLoginController {

    private static final Logger log = LoggerFactory.getLogger(AppleLoginController.class);
    private static final int MAX_TOKEN_LENGTH = 4096;

    private final AppleProperties properties;
    private final AppleIdentityTokens identityTokens;
    private final SocialLoginService socialLogin;

    AppleLoginController(AppleProperties properties, AppleIdentityTokens identityTokens,
            SocialLoginService socialLogin) {
        this.properties = properties;
        this.identityTokens = identityTokens;
        this.socialLogin = socialLogin;
    }

    @PostMapping("/auth/apple/token")
    @ApiResponse(responseCode = "200", description = "회원이면 토큰, 처음 온 사람이면 가입 토큰 (signupToken이 있는지로 가른다)",
            content = @Content(schema = @Schema(oneOf = {AuthController.TokenResponse.class,
                    AuthController.SignupResponse.class})))
    ResponseEntity<?> token(@RequestBody AppleTokenRequest body) {
        if (!properties.configured()) {
            throw new SceneException(ErrorCode.SERVICE_UNAVAILABLE);
        }
        String token = body.identityToken();
        String nonce = body.nonce();
        if (token == null || token.length() > MAX_TOKEN_LENGTH || !Pkce.isVerifier(nonce)) {
            throw new SceneException(ErrorCode.UNAUTHORIZED);
        }
        AppleIdentityTokens.Identity identity;
        try {
            identity = identityTokens.verify(token);
        } catch (AppleLoginException e) {
            log.warn("애플 로그인: {}", e.getMessage());
            throw new SceneException(e.unavailable() ? ErrorCode.SERVICE_UNAVAILABLE : ErrorCode.UNAUTHORIZED);
        }
        if (identity.nonce() == null || !Pkce.matches(nonce, identity.nonce())) {
            log.warn("애플 로그인: nonce 불일치");
            throw new SceneException(ErrorCode.UNAUTHORIZED);
        }
        return AuthController.appResponse(socialLogin.loginOnce(nonce, AppleIdentityTokens.ACCEPTED_FOR,
                LoginProvider.APPLE, identity.userId(), Boolean.TRUE.equals(body.choosesWithdrawal())));
    }

    /**
     * @param identityToken 애플이 앱에 준 ID 토큰
     * @param nonce 앱이 만든 원래 값 (43~128자). 애플에는 이 값의 SHA-256을 base64url로 넘긴다
     * @param choosesWithdrawal 탈퇴 취소를 고르는 화면이 있는 앱인가 (빌드 8부터 늘 참)
     */
    record AppleTokenRequest(@Nullable String identityToken, @Nullable String nonce,
            @Nullable Boolean choosesWithdrawal) {
    }
}
