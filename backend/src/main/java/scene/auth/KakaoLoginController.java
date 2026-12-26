package scene.auth;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import scene.auth.kakao.KakaoClient;
import scene.auth.kakao.KakaoLoginException;
import scene.auth.kakao.KakaoProperties;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.AuthCookies;
import scene.user.LoginProvider;

/**
 * 카카오 로그인 (서버가 받는 OAuth). 웹 · 앱 모두 시스템 브라우저로 {@code /authorize}를 열고, 카카오가 {@code /callback}으로
 * 돌려보낸다.
 *
 * <ul>
 *   <li>state(로그인 CSRF) · 카카오용 PKCE verifier · 앱의 code_challenge · 돌아갈 경로는 서명한 짧은 쿠키에 둔다.
 *       시작한 브라우저와 콜백을 받는 브라우저가 같아서 표가 필요 없다.</li>
 *   <li>웹: 세션 쿠키를 구워 웹으로. 앱: 토큰 대신 일회용 코드를 앱 주소로 보내고, 앱이 자기 verifier와 함께
 *       {@code POST /auth/app/exchange}로 바꿔 간다 (다른 앱이 같은 주소를 가로채도 verifier가 없다, RFC 8252).</li>
 *   <li>콜백 실패는 JSON이 아니라 웹 · 앱 주소에 {@code error=LOGIN_FAILED}로 보낸다 (사람이 보는 브라우저 화면이다).
 *       이유는 로그에만.</li>
 *   <li>{@code purpose=withdrawal}: 탈퇴 직전 본인 확인. 카카오에서 다시 로그인하게 하고 증거만 준다
 *       ({@link WithdrawalProofs}).</li>
 * </ul>
 */
@RestController
@RequestMapping("/auth/kakao")
class KakaoLoginController {

    private static final Logger log = LoggerFactory.getLogger(KakaoLoginController.class);

    static final String CALLBACK_PATH = "/auth/kakao/callback";
    static final String STATE_TYPE = "oauth-state+jwt";
    static final Duration STATE_LIFETIME = Duration.ofMinutes(10);

    private static final String STATE = "st";
    private static final String VERIFIER = "cv";
    private static final String CLIENT = "cl";
    private static final String APP_CHALLENGE = "ch";
    private static final String REDIRECT = "rd";
    private static final String WITHDRAWAL = "wd";

    private final KakaoProperties properties;
    private final KakaoClient kakao;
    private final SignedTokens signed;
    private final SocialLoginService socialLogin;
    private final WithdrawalProofs proofs;
    private final LoginRedirects redirects;
    private final Clock clock;

    KakaoLoginController(KakaoProperties properties, KakaoClient kakao, SignedTokens signed,
            SocialLoginService socialLogin, WithdrawalProofs proofs, LoginRedirects redirects, Clock clock) {
        this.properties = properties;
        this.kakao = kakao;
        this.signed = signed;
        this.socialLogin = socialLogin;
        this.proofs = proofs;
        this.redirects = redirects;
        this.clock = clock;
    }

    @GetMapping("/authorize")
    ResponseEntity<Void> authorize(@RequestParam String client,
            @RequestParam(name = "code_challenge", required = false) @Nullable String codeChallenge,
            @RequestParam(name = "code_challenge_method", required = false) @Nullable String codeChallengeMethod,
            @RequestParam(required = false) @Nullable String redirect,
            @RequestParam(required = false) @Nullable String purpose) {
        if (!properties.configured()) {
            throw new SceneException(ErrorCode.SERVICE_UNAVAILABLE);
        }
        ClientType clientType = clientType(client);
        boolean withdrawal = withdrawal(purpose);
        Map<String, Object> claims = new HashMap<>();
        if (clientType == ClientType.APP) {
            boolean s256 = codeChallengeMethod == null || codeChallengeMethod.equals("S256");
            if (!s256 || !Pkce.isChallenge(codeChallenge)) {
                throw new SceneException(ErrorCode.MALFORMED_REQUEST);
            }
            claims.put(APP_CHALLENGE, codeChallenge);
        } else {
            if (!redirects.webConfigured()) {
                throw new SceneException(ErrorCode.SERVICE_UNAVAILABLE);
            }
            String path = LoginRedirects.safePath(redirect);
            if (path != null) {
                claims.put(REDIRECT, path);
            }
        }
        String state = Pkce.randomValue();
        String verifier = Pkce.randomValue();
        claims.put(STATE, state);
        claims.put(VERIFIER, verifier);
        claims.put(CLIENT, clientType.name());
        claims.put(WITHDRAWAL, withdrawal);
        String cookie = signed.sign(STATE_TYPE, STATE_LIFETIME, claims).token();

        return found(URI.create(kakao.authorizeUrl(state, Pkce.challenge(verifier), withdrawal)))
                .header(HttpHeaders.SET_COOKIE, AuthCookies.oauth(cookie, CALLBACK_PATH, STATE_LIFETIME).toString())
                .build();
    }

    @GetMapping("/callback")
    ResponseEntity<Void> callback(@RequestParam(required = false) @Nullable String code,
            @RequestParam(required = false) @Nullable String state,
            @RequestParam(required = false) @Nullable String error,
            @CookieValue(name = AuthCookies.OAUTH, required = false) @Nullable String cookie) {
        Optional<Map<String, Object>> saved = cookie == null ? Optional.empty() : signed.read(STATE_TYPE, cookie);
        if (saved.isEmpty()) {
            // 어느 쪽에서 시작했는지 모른다. 앱도 시스템 브라우저라 웹 실패 화면이 보인다
            log.info("카카오 콜백: 상태 쿠키 없음 또는 만료");
            return failed(ClientType.WEB, false);
        }
        Map<String, Object> claims = saved.get();
        ClientType client = ClientType.valueOf((String) claims.get(CLIENT));
        boolean withdrawal = Boolean.TRUE.equals(claims.get(WITHDRAWAL));
        if (error != null) {
            log.info("카카오 콜백: 사용자 거절 또는 카카오 오류 ({})", error.length() > 40 ? "긴 값" : error);
            return failed(client, withdrawal);
        }
        if (code == null || state == null || !same(state, (String) claims.get(STATE)) || !properties.configured()) {
            log.warn("카카오 콜백: state 불일치 또는 코드 없음");
            return failed(client, withdrawal);
        }

        String kakaoUserId;
        try {
            kakaoUserId = kakao.fetchUserId(code, (String) claims.get(VERIFIER));
        } catch (KakaoLoginException e) {
            log.warn("카카오 콜백: {}", e.getMessage());
            return failed(client, withdrawal);
        }

        if (withdrawal) {
            // 본인 확인만: 세션도 가입 토큰도 만들지 않는다
            return client == ClientType.APP
                    ? redirect(redirects.appWithdrawal(proofs.appCode((String) claims.get(APP_CHALLENGE), kakaoUserId))).build()
                    : redirect(redirects.webWithdrawal())
                            .header(HttpHeaders.SET_COOKIE, AuthCookies.withdrawal(proofs.webCookie(kakaoUserId),
                                    WithdrawalProofs.COOKIE_LIFETIME).toString())
                            .build();
        }
        if (client == ClientType.APP) {
            String appCode = socialLogin.appCode((String) claims.get(APP_CHALLENGE), LoginProvider.KAKAO, kakaoUserId);
            return redirect(redirects.app(appCode)).build();
        }
        return switch (socialLogin.login(LoginProvider.KAKAO, kakaoUserId, ClientType.WEB, true)) {
            case SocialLoginService.Outcome.LoggedIn loggedIn -> {
                LoginSessionService.Tokens tokens = loggedIn.tokens();
                Duration cookieAge = Duration.between(clock.instant(), tokens.refreshTokenExpiresAt());
                yield redirect(redirects.web((String) claims.get(REDIRECT)))
                        .header(HttpHeaders.SET_COOKIE, AuthCookies.access(tokens.accessToken(), cookieAge).toString())
                        .header(HttpHeaders.SET_COOKIE, AuthCookies.refresh(tokens.refreshToken(), cookieAge).toString())
                        .build();
            }
            case SocialLoginService.Outcome.Signup signup -> redirect(redirects.webSignup())
                    .header(HttpHeaders.SET_COOKIE, AuthCookies.signup(signup.signupToken().token(),
                            SignupTokens.LIFETIME).toString())
                    .build();
            case SocialLoginService.Outcome.Rejected rejected -> failed(ClientType.WEB, false);
        };
    }

    private ResponseEntity<Void> failed(ClientType client, boolean withdrawal) {
        URI to = client == ClientType.APP
                ? withdrawal ? redirects.appWithdrawalFailed() : redirects.appFailed()
                : withdrawal ? redirects.webWithdrawalFailed() : redirects.webFailed();
        return redirect(to).build();
    }

    /** 콜백의 이동: 상태 쿠키는 한 번 쓰고 지운다 */
    private static ResponseEntity.BodyBuilder redirect(URI to) {
        return found(to).header(HttpHeaders.SET_COOKIE, AuthCookies.clearOauth(CALLBACK_PATH).toString());
    }

    private static ResponseEntity.BodyBuilder found(URI to) {
        return ResponseEntity.status(HttpStatus.FOUND).location(to).cacheControl(CacheControl.noStore());
    }

    private static ClientType clientType(String client) {
        return switch (client) {
            case "web" -> ClientType.WEB;
            case "app" -> ClientType.APP;
            default -> throw new SceneException(ErrorCode.MALFORMED_REQUEST);
        };
    }

    /** 없으면 로그인. 용도는 서명한 상태 쿠키에 넣고, 콜백 주소에 붙어 온 값은 보지 않는다 */
    private static boolean withdrawal(@Nullable String purpose) {
        if (purpose == null || purpose.equals("login")) {
            return false;
        }
        if (purpose.equals("withdrawal")) {
            return true;
        }
        throw new SceneException(ErrorCode.MALFORMED_REQUEST);
    }

    private static boolean same(String a, @Nullable String b) {
        return b != null && MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
