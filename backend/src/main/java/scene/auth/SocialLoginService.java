package scene.auth;

import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.user.LoginMethod;
import scene.user.LoginMethodRepository;
import scene.user.LoginProvider;
import scene.user.User;
import scene.user.UserStatus;
import scene.user.WithdrawalCancellation;

/**
 * 소셜 로그인이 끝난 뒤: 가입한 회원이면 세션 시작, 처음 온 사람이면 가입 토큰.
 * 제공자(카카오 등)와 상관없는 부분이다.
 */
@Service
public class SocialLoginService {

    private static final Logger log = LoggerFactory.getLogger(SocialLoginService.class);

    private final LoginMethodRepository loginMethods;
    private final LoginSessionService sessions;
    private final SignupTokens signupTokens;
    private final ExchangeCodes exchangeCodes;
    private final UsedNonces usedNonces;
    private final WithdrawalCancellation cancellation;

    SocialLoginService(LoginMethodRepository loginMethods, LoginSessionService sessions, SignupTokens signupTokens,
            ExchangeCodes exchangeCodes, UsedNonces usedNonces, WithdrawalCancellation cancellation) {
        this.loginMethods = loginMethods;
        this.sessions = sessions;
        this.signupTokens = signupTokens;
        this.exchangeCodes = exchangeCodes;
        this.usedNonces = usedNonces;
        this.cancellation = cancellation;
    }

    /**
     * 정지 회원도 로그인은 된다 (정지 안내를 보려면). 막는 것은 요청마다 회원 상태 필터.
     * 탈퇴 대기 회원도 로그인되고, 취소할지는 들어와서 직접 고른다 ({@code DELETE /me/withdrawal}).
     * 탈퇴 완료 회원의 로그인 수단은 탈퇴 처리 때 지워지므로 보통 여기 오지 않지만, 남아 있어도 로그인시키지 않는다.
     *
     * @param choosesWithdrawal 취소를 고르는 화면이 있나. 없는 옛 앱(빌드 7까지)은 로그인하면 바로 취소된다:
     *                          고를 화면이 없는데 대기만 이어지면 모르는 사이 계정이 지워진다. 빌드 7을 내리면 지운다
     */
    @Transactional
    public Outcome login(LoginProvider provider, String providerUserId, ClientType client, boolean choosesWithdrawal) {
        if (!choosesWithdrawal) {
            log.info("옛 앱 로그인 (탈퇴 취소를 고르는 화면이 없음)");
        }
        Optional<LoginMethod> method = loginMethods.findByProviderAndProviderUserId(provider, providerUserId);
        if (method.isEmpty()) {
            return new Outcome.Signup(signupTokens.issue(provider, providerUserId));
        }
        User user = method.get().getUser();
        if (user.getStatus() == UserStatus.WITHDRAWN) {
            return new Outcome.Rejected();
        }
        boolean canceled = false;
        if (user.getStatus() == UserStatus.WITHDRAWAL_PENDING) {
            UserStatus locked = choosesWithdrawal ? cancellation.lock(user.getId()) : cancellation.cancel(user.getId());
            if (locked == UserStatus.WITHDRAWN) {
                // 완료 작업이 먼저 회원 행을 잡았다: 로그인 수단까지 지워졌으므로 처음 온 사람이다
                return new Outcome.Signup(signupTokens.issue(provider, providerUserId));
            }
            canceled = !choosesWithdrawal && locked == UserStatus.WITHDRAWAL_PENDING;
        }
        return new Outcome.LoggedIn(sessions.start(user, client), canceled);
    }

    /** 앱이 ID 토큰을 직접 보내는 로그인 (애플). 검증을 마친 뒤 부른다. 이미 쓴 nonce면 같은 토큰을 다시 보낸 것이라 거절 */
    @Transactional
    public Outcome loginOnce(String nonce, Duration keepNonceFor, LoginProvider provider, String providerUserId,
            boolean choosesWithdrawal) {
        if (!usedNonces.use(nonce, keepNonceFor)) {
            return new Outcome.Rejected();
        }
        return login(provider, providerUserId, ClientType.APP, choosesWithdrawal);
    }

    /** 앱: 콜백은 토큰 대신 일회용 코드를 준다 */
    public String appCode(String codeChallenge, LoginProvider provider, String providerUserId) {
        return exchangeCodes.create(ExchangeCodes.Purpose.LOGIN, codeChallenge, provider, providerUserId);
    }

    /** 앱이 코드와 자기 verifier로 바꿔 간다. 코드가 없거나 만료 · verifier가 틀리면 거절 */
    @Transactional
    public Outcome exchange(String code, String codeVerifier, boolean choosesWithdrawal) {
        return exchangeCodes.take(ExchangeCodes.Purpose.LOGIN, code)
                .filter(entry -> Pkce.matches(codeVerifier, entry.codeChallenge()))
                .map(entry -> login(entry.provider(), entry.providerUserId(), ClientType.APP, choosesWithdrawal))
                .orElseGet(Outcome.Rejected::new);
    }

    public sealed interface Outcome {

        /** @param withdrawalCanceled 이 로그인으로 탈퇴 신청이 취소됐나 */
        record LoggedIn(LoginSessionService.Tokens tokens, boolean withdrawalCanceled) implements Outcome {
        }

        record Signup(SignedTokens.Signed signupToken) implements Outcome {
        }

        record Rejected() implements Outcome {
        }
    }
}
