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
import org.springframework.stereotype.Component;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.AuthCookies;
import scene.user.LoginProvider;

/**
 * 브라우저를 다녀오는 소셜 로그인 (서버가 받는 OAuth, 카카오 · 구글 공용). 웹 · 앱 모두 시스템 브라우저로
 * {@code /authorize}를 열고, 제공자가 {@code /callback}으로 돌려보낸다.
 *
 * <ul>
 *   <li>state(로그인 CSRF) · 제공자용 PKCE verifier · 앱의 code_challenge · 돌아갈 경로는 서명한 짧은 쿠키에 둔다.
 *       시작한 브라우저와 콜백을 받는 브라우저가 같아서 표가 필요 없다. 쿠키의 경로와 서명 종류가 제공자마다 달라,
 *       한쪽에서 시작한 로그인을 다른 쪽 콜백으로 끝낼 수 없다.</li>
 *   <li>웹: 세션 쿠키를 구워 웹으로. 앱: 토큰 대신 일회용 코드를 앱 주소로 보내고, 앱이 자기 verifier와 함께
 *       {@code POST /auth/app/exchange}로 바꿔 간다 (다른 앱이 같은 주소를 가로채도 verifier가 없다, RFC 8252).</li>
 *   <li>콜백 실패는 JSON이 아니라 웹 · 앱 주소에 {@code error=LOGIN_FAILED}로 보낸다 (사람이 보는 브라우저 화면이다).
 *       이유는 로그에만.</li>
 *   <li>{@code purpose=withdrawal}: 탈퇴 직전 본인 확인. 제공자에서 다시 확인하게 하고 증거만 준다
 *       ({@link WithdrawalProofs}).</li>
 * </ul>
 */
@Component
class BrowserLogin {

    private static final Logger log = LoggerFactory.getLogger(BrowserLogin.class);

    static final Duration STATE_LIFETIME = Duration.ofMinutes(10);

    private static final String STATE = "st";
    private static final String VERIFIER = "cv";
    private static final String CLIENT = "cl";
    private static final String APP_CHALLENGE = "ch";
    private static final String REDIRECT = "rd";
    private static final String WITHDRAWAL = "wd";

    private final SignedTokens signed;
    private final SocialLoginService socialLogin;
    private final WithdrawalProofs proofs;
    private final LoginRedirects redirects;
    private final Clock clock;

    BrowserLogin(SignedTokens signed, SocialLoginService socialLogin, WithdrawalProofs proofs,
            LoginRedirects redirects, Clock clock) {
        this.signed = signed;
        this.socialLogin = socialLogin;
        this.proofs = proofs;
        this.redirects = redirects;
        this.clock = clock;
    }

    /**
     * @param path 이 제공자의 경로 ({@code /auth/kakao}). 상태 쿠키는 그 아래 콜백에만 간다
     * @param stateType 상태 쿠키의 서명 종류. 제공자마다 다르다
     */
    record Provider(LoginProvider id, String path, String stateType, SocialLoginClient client) {

        String callbackPath() {
            return path + "/callback";
        }
    }

    ResponseEntity<Void> authorize(Provider provider, String client, @Nullable String codeChallenge,
            @Nullable String codeChallengeMethod, @Nullable String redirect, @Nullable String purpose) {
        if (!provider.client().configured()) {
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
        String cookie = signed.sign(provider.stateType(), STATE_LIFETIME, claims).token();

        return found(URI.create(provider.client().authorizeUrl(state, Pkce.challenge(verifier), withdrawal)))
                .header(HttpHeaders.SET_COOKIE, AuthCookies.oauth(cookie, provider.callbackPath(), STATE_LIFETIME).toString())
                .build();
    }

    ResponseEntity<Void> callback(Provider provider, @Nullable String code, @Nullable String state,
            @Nullable String error, @Nullable String cookie) {
        Optional<Map<String, Object>> saved = cookie == null ? Optional.empty() : signed.read(provider.stateType(), cookie);
        if (saved.isEmpty()) {
            // 어느 쪽에서 시작했는지 모른다. 앱도 시스템 브라우저라 웹 실패 화면이 보인다
            log.info("{} 콜백: 상태 쿠키 없음 또는 만료", provider.id());
            return failed(provider, ClientType.WEB, false);
        }
        Map<String, Object> claims = saved.get();
        ClientType client = ClientType.valueOf((String) claims.get(CLIENT));
        boolean withdrawal = Boolean.TRUE.equals(claims.get(WITHDRAWAL));
        if (error != null) {
            log.info("{} 콜백: 사용자 거절 또는 제공자 오류 ({})", provider.id(), error.length() > 40 ? "긴 값" : error);
            return failed(provider, client, withdrawal);
        }
        if (code == null || state == null || !same(state, (String) claims.get(STATE))
                || !provider.client().configured()) {
            log.warn("{} 콜백: state 불일치 또는 코드 없음", provider.id());
            return failed(provider, client, withdrawal);
        }

        String providerUserId;
        try {
            providerUserId = provider.client().fetchUserId(code, (String) claims.get(VERIFIER));
        } catch (SocialLoginException e) {
            log.warn("{} 콜백: {}", provider.id(), e.getMessage());
            return failed(provider, client, withdrawal);
        }

        if (withdrawal) {
            // 본인 확인만: 세션도 가입 토큰도 만들지 않는다
            return client == ClientType.APP
                    ? redirect(provider, redirects.appWithdrawal(proofs.appCode((String) claims.get(APP_CHALLENGE),
                            provider.id(), providerUserId))).build()
                    : redirect(provider, redirects.webWithdrawal())
                            .header(HttpHeaders.SET_COOKIE, AuthCookies.withdrawal(proofs.webCookie(provider.id(), providerUserId),
                                    WithdrawalProofs.COOKIE_LIFETIME).toString())
                            .build();
        }
        if (client == ClientType.APP) {
            String appCode = socialLogin.appCode((String) claims.get(APP_CHALLENGE), provider.id(), providerUserId);
            return redirect(provider, redirects.app(appCode)).build();
        }
        return switch (socialLogin.login(provider.id(), providerUserId, ClientType.WEB, true)) {
            case SocialLoginService.Outcome.LoggedIn loggedIn -> {
                LoginSessionService.Tokens tokens = loggedIn.tokens();
                Duration cookieAge = Duration.between(clock.instant(), tokens.refreshTokenExpiresAt());
                yield redirect(provider, redirects.web((String) claims.get(REDIRECT)))
                        .header(HttpHeaders.SET_COOKIE, AuthCookies.access(tokens.accessToken(), cookieAge).toString())
                        .header(HttpHeaders.SET_COOKIE, AuthCookies.refresh(tokens.refreshToken(), cookieAge).toString())
                        .build();
            }
            case SocialLoginService.Outcome.Signup signup -> redirect(provider, redirects.webSignup())
                    .header(HttpHeaders.SET_COOKIE, AuthCookies.signup(signup.signupToken().token(),
                            SignupTokens.LIFETIME).toString())
                    .build();
            case SocialLoginService.Outcome.Rejected rejected -> failed(provider, ClientType.WEB, false);
        };
    }

    private ResponseEntity<Void> failed(Provider provider, ClientType client, boolean withdrawal) {
        URI to = client == ClientType.APP
                ? withdrawal ? redirects.appWithdrawalFailed() : redirects.appFailed()
                : withdrawal ? redirects.webWithdrawalFailed() : redirects.webFailed();
        return redirect(provider, to).build();
    }

    /** 콜백의 이동: 상태 쿠키는 한 번 쓰고 지운다 */
    private static ResponseEntity.BodyBuilder redirect(Provider provider, URI to) {
        return found(to).header(HttpHeaders.SET_COOKIE, AuthCookies.clearOauth(provider.callbackPath()).toString());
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
