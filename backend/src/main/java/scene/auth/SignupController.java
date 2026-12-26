package scene.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.moderation.CleanText;
import scene.common.security.AuthCookies;
import scene.user.Nickname;
import scene.user.NicknameChecks;
import scene.user.ProfileText;
import scene.user.RealName;
import scene.user.Terms;

/**
 * 가입 (소셜 로그인 뒤 회원이 없던 사람). 가입 토큰은 앱 = 본문, 웹 = {@code scene_signup} 쿠키.
 * 본문에 있으면 본문만 본다. 응답은 로그인과 같다: 앱은 본문에 토큰, 웹은 쿠키 + 만료 시각.
 * 쿠키로 오면 Origin 검사를 이미 거쳤다 (OriginCheckFilter).
 */
@RestController
class SignupController {

    private final SignupTokens signupTokens;
    private final SignupService signup;
    private final NicknameChecks nicknames;
    private final Clock clock;

    SignupController(SignupTokens signupTokens, SignupService signup, NicknameChecks nicknames, Clock clock) {
        this.signupTokens = signupTokens;
        this.signup = signup;
        this.nicknames = nicknames;
        this.clock = clock;
    }

    @PostMapping("/auth/signup")
    ResponseEntity<AuthController.TokenResponse> signUp(@Valid @RequestBody SignupRequest body,
            @CookieValue(name = AuthCookies.SIGNUP, required = false) @Nullable String cookie) {
        boolean fromApp = body.signupToken() != null && !body.signupToken().isEmpty();
        SignupTokens.SocialAccount account = account(fromApp ? body.signupToken() : cookie);
        ClientType client = fromApp ? ClientType.APP : ClientType.WEB;

        List<Terms.Agreed> agreed = body.agreements().stream()
                .map(a -> new Terms.Agreed(a.type(), a.version()))
                .toList();
        LoginSessionService.Tokens tokens = signup.signUp(account, client, agreed, body.nickname(), body.realName(),
                body.bio(), Boolean.TRUE.equals(body.deadlineAlert()));

        if (client == ClientType.APP) {
            return ResponseEntity.status(HttpStatus.CREATED).body(AuthController.TokenResponse.forApp(tokens));
        }
        Duration cookieAge = Duration.between(clock.instant(), tokens.refreshTokenExpiresAt());
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(HttpHeaders.SET_COOKIE, AuthCookies.access(tokens.accessToken(), cookieAge).toString())
                .header(HttpHeaders.SET_COOKIE, AuthCookies.refresh(tokens.refreshToken(), cookieAge).toString())
                .header(HttpHeaders.SET_COOKIE, AuthCookies.clearSignup().toString())
                .body(AuthController.TokenResponse.forWeb(tokens));
    }

    /** 적는 동안 미리 보기. 가입 중인 사람만 부를 수 있고, 규칙에 안 맞으면 400 */
    @PostMapping("/auth/signup/nickname-check")
    NicknameChecks.NicknameCheck checkSignupNickname(@Valid @RequestBody NicknameCheckRequest body,
            @CookieValue(name = AuthCookies.SIGNUP, required = false) @Nullable String cookie) {
        boolean fromApp = body.signupToken() != null && !body.signupToken().isEmpty();
        SignupTokens.SocialAccount account = account(fromApp ? body.signupToken() : cookie);
        return nicknames.check(account.provider() + ":" + account.providerUserId(), null, body.nickname());
    }

    private SignupTokens.SocialAccount account(@Nullable String token) {
        if (token == null || token.isEmpty()) {
            throw new SceneException(ErrorCode.UNAUTHORIZED);
        }
        return signupTokens.read(token).orElseThrow(() -> new SceneException(ErrorCode.UNAUTHORIZED));
    }

    record NicknameCheckRequest(@Nullable String signupToken, @NotNull @Nickname @CleanText String nickname) {

        NicknameCheckRequest {
            nickname = ProfileText.clean(nickname);
        }
    }

    /** @param deadlineAlert 선택: 스크랩한 행사의 마감 알림을 켠다. 약관이 아니라 알림 설정이라 동의 목록에 섞지 않는다 */
    record SignupRequest(@Nullable String signupToken, @NotNull @Size(max = 10) List<@NotNull Agreement> agreements,
            @NotNull @Nickname @CleanText String nickname, @Nullable @RealName String realName,
            @Nullable @Size(max = 30) @CleanText String bio,
            @Nullable Boolean deadlineAlert) {

        SignupRequest {
            nickname = ProfileText.clean(nickname);
            realName = ProfileText.clean(realName);
            bio = ProfileText.clean(bio);
        }
    }

    record Agreement(@Nullable String type, @Nullable String version) {
    }
}
