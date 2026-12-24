package scene.auth;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.user.LoginMethod;
import scene.user.LoginMethodRepository;
import scene.user.LoginProvider;
import scene.user.User;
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
    private final JdbcClient jdbc;
    private final Clock clock;

    SocialLoginService(LoginMethodRepository loginMethods, LoginSessionService sessions, SignupTokens signupTokens,
            ExchangeCodes exchangeCodes, UsedNonces usedNonces, JdbcClient jdbc, Clock clock) {
        this.loginMethods = loginMethods;
        this.sessions = sessions;
        this.signupTokens = signupTokens;
        this.exchangeCodes = exchangeCodes;
        this.usedNonces = usedNonces;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * 정지 회원도 로그인은 된다 (정지 안내를 보려면). 막는 것은 요청마다 회원 상태 필터.
     * 탈퇴 대기 회원은 로그인하면 탈퇴가 취소된다.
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
        User user = method.get().getUser();
        boolean canceled = false;
        if (user.getStatus() == UserStatus.WITHDRAWAL_PENDING) {
            canceled = cancelWithdrawal(user.getId());
            if (!canceled && withdrawn(user.getId())) {
                // 완료 작업이 먼저 회원 행을 잡았다: 로그인 수단까지 지워졌으므로 처음 온 사람이다
                return new Outcome.Signup(signupTokens.issue(provider, providerUserId));
            }
        }
        return new Outcome.LoggedIn(sessions.start(user, client), canceled);
    }

    /** 완료 작업이 이 회원을 지우는 중이면 끝날 때까지 기다리고, 끝난 뒤면 바꾸지 않는다. 정지 중에 탈퇴한 회원은 정지로 돌아온다 */
    private boolean cancelWithdrawal(long userId) {
        // 잠근 뒤 새 질의로 정지를 읽는다: 그 사이 정지가 풀렸으면 풀린 것으로
        jdbc.sql("SELECT id FROM users WHERE id = :user FOR NO KEY UPDATE").param("user", userId).query(Long.class).single();
        return jdbc.sql("""
                        UPDATE users SET status = CASE WHEN EXISTS (SELECT 1 FROM user_suspensions s
                                                                    WHERE s.user_id = users.id AND s.lifted_at IS NULL)
                                                       THEN 'SUSPENDED' ELSE 'ACTIVE' END,
                                         withdrawal_requested_at = NULL,
                                         delete_posts_on_withdrawal = false, updated_at = :now
                        WHERE id = :user AND status = 'WITHDRAWAL_PENDING'
                        """)
                .param("now", Timestamp.from(clock.instant()))
                .param("user", userId)
                .update() == 1;
    }

    private boolean withdrawn(long userId) {
        return jdbc.sql("SELECT status = 'WITHDRAWN' FROM users WHERE id = :user")
                .param("user", userId)
                .query(Boolean.class)
                .single();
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

        /** @param withdrawalCanceled 이 로그인으로 탈퇴 신청이 취소됐나 */
        record LoggedIn(LoginSessionService.Tokens tokens, boolean withdrawalCanceled) implements Outcome {
        }

        record Signup(SignedTokens.Signed signupToken) implements Outcome {
        }

        record Rejected() implements Outcome {
        }
    }
}
