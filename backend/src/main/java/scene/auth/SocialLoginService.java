package scene.auth;

import java.time.Duration;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.user.LoginMethod;
import scene.user.LoginMethodRepository;
import scene.user.LoginProvider;
import scene.user.UserStatus;

/**
 * 소셜 로그인이 끝난 뒤: 가입한 회원이면 세션 시작, 처음 온 사람이면 가입 토큰.
 * 제공자(카카오 등)와 상관없는 부분이다.
 */
@Service
public class SocialLoginService {

    private final LoginMethodRepository loginMethods;
    private final LoginSessionService sessions;
    private final SignupTokens signupTokens;
    private final ExchangeCodes exchangeCodes;
    private final UsedNonces usedNonces;

    SocialLoginService(LoginMethodRepository loginMethods, LoginSessionService sessions, SignupTokens signupTokens,
            ExchangeCodes exchangeCodes, UsedNonces usedNonces) {
        this.loginMethods = loginMethods;
        this.sessions = sessions;
        this.signupTokens = signupTokens;
        this.exchangeCodes = exchangeCodes;
        this.usedNonces = usedNonces;
    }

    /**
     * 정지 · 탈퇴 대기 회원도 로그인은 된다 (정지 안내 · 탈퇴 복구 화면을 보려면). 막는 것은 요청마다 회원 상태 필터.
     * 탈퇴 완료 회원의 로그인 수단은 탈퇴 처리 때 지워지므로 보통 여기 오지 않지만, 남아 있어도 로그인시키지 않는다.
     */
    @Transactional
    public Outcome login(LoginProvider provider, String providerUserId, ClientType client) {
        Optional<LoginMethod> method = loginMethods.findByProviderAndProviderUserId(provider, providerUserId);
        if (method.isEmpty()) {
            return new Outcome.Signup(signupTokens.issue(provider, providerUserId));
        }
        if (method.get().getUser().getStatus() == UserStatus.WITHDRAWN) {
            return new Outcome.Rejected();
        }
        return new Outcome.LoggedIn(sessions.start(method.get().getUser(), client));
    }

    /** 앱이 ID 토큰을 직접 보내는 로그인 (애플). 검증을 마친 뒤 부른다. 이미 쓴 nonce면 같은 토큰을 다시 보낸 것이라 거절 */
    @Transactional
    public Outcome loginOnce(String nonce, Duration keepNonceFor, LoginProvider provider, String providerUserId) {
        if (!usedNonces.use(nonce, keepNonceFor)) {
            return new Outcome.Rejected();
        }
        return login(provider, providerUserId, ClientType.APP);
    }

    /** 앱: 콜백은 토큰 대신 일회용 코드를 준다 */
    public String appCode(String codeChallenge, LoginProvider provider, String providerUserId) {
        return exchangeCodes.create(codeChallenge, provider, providerUserId);
    }

    /** 앱이 코드와 자기 verifier로 바꿔 간다. 코드가 없거나 만료 · verifier가 틀리면 거절 */
    @Transactional
    public Outcome exchange(String code, String codeVerifier) {
        return exchangeCodes.take(code)
                .filter(entry -> Pkce.matches(codeVerifier, entry.codeChallenge()))
                .map(entry -> login(entry.provider(), entry.providerUserId(), ClientType.APP))
                .orElseGet(Outcome.Rejected::new);
    }

    public sealed interface Outcome {

        record LoggedIn(LoginSessionService.Tokens tokens) implements Outcome {
        }

        record Signup(SignedTokens.Signed signupToken) implements Outcome {
        }

        record Rejected() implements Outcome {
        }
    }
}
