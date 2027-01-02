package scene.auth;

import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import scene.auth.google.GoogleClient;
import scene.common.security.AuthCookies;
import scene.user.LoginProvider;

/** 구글 로그인. 흐름은 {@link BrowserLogin}. 설정이 없으면 503이고 앱과 웹은 버튼을 숨긴다 ({@code /app/features}) */
@RestController
@RequestMapping(GoogleLoginController.PATH)
class GoogleLoginController {

    static final String PATH = "/auth/google";

    private final BrowserLogin login;
    private final BrowserLogin.Provider provider;

    GoogleLoginController(BrowserLogin login, GoogleClient client) {
        this.login = login;
        this.provider = new BrowserLogin.Provider(LoginProvider.GOOGLE, PATH, "google-oauth-state+jwt", client);
    }

    @GetMapping("/authorize")
    ResponseEntity<Void> authorize(@RequestParam String client,
            @RequestParam(name = "code_challenge", required = false) @Nullable String codeChallenge,
            @RequestParam(name = "code_challenge_method", required = false) @Nullable String codeChallengeMethod,
            @RequestParam(required = false) @Nullable String redirect,
            @RequestParam(required = false) @Nullable String purpose) {
        return login.authorize(provider, client, codeChallenge, codeChallengeMethod, redirect, purpose);
    }

    @GetMapping("/callback")
    ResponseEntity<Void> callback(@RequestParam(required = false) @Nullable String code,
            @RequestParam(required = false) @Nullable String state,
            @RequestParam(required = false) @Nullable String error,
            @CookieValue(name = AuthCookies.OAUTH, required = false) @Nullable String cookie) {
        return login.callback(provider, code, state, error, cookie);
    }
}
