package scene.auth;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.notification.NotificationCategory;
import scene.notification.NotificationChoices;
import scene.user.LoginMethod;
import scene.user.LoginMethodRepository;
import scene.user.Terms;
import scene.user.TermsAgreement;
import scene.user.TermsAgreementRepository;
import scene.user.User;
import scene.user.UserRepository;

/**
 * 가입: 회원 · 로그인 수단 · 약관 동의 · 세션을 한 트랜잭션에서 (db.md 가입 방침).
 * 닉네임 · 실명 · 소개는 요청에서 정규화 · 규칙 검사를 마친 값이다.
 */
@Service
class SignupService {

    private final LoginMethodRepository loginMethods;
    private final UserRepository users;
    private final TermsAgreementRepository agreements;
    private final LoginSessionService sessions;
    private final NotificationChoices notificationChoices;
    private final JdbcClient jdbc;
    private final Clock clock;

    SignupService(LoginMethodRepository loginMethods, UserRepository users, TermsAgreementRepository agreements,
            LoginSessionService sessions, NotificationChoices notificationChoices, JdbcClient jdbc, Clock clock) {
        this.loginMethods = loginMethods;
        this.users = users;
        this.agreements = agreements;
        this.sessions = sessions;
        this.notificationChoices = notificationChoices;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional
    public LoginSessionService.Tokens signUp(SignupTokens.SocialAccount account, ClientType client,
            Collection<Terms.Agreed> agreed, String nickname, @Nullable String realName, @Nullable String bio,
            boolean deadlineAlert) {
        // 같은 소셜 계정의 가입은 한 줄로 세운다. 두 번째는 첫 번째 커밋 뒤 아래 '먼저 찾기'에서 ALREADY_SIGNED_UP.
        // 잠금이 없으면 회원 INSERT가 먼저라 닉네임 유일 인덱스에서 NICKNAME_TAKEN이 나와 앱이 잘못 안내한다
        jdbc.sql("SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))) AS locked")
                .param("key", account.provider().name() + ":" + account.providerUserId())
                .query(Integer.class)
                .single();
        if (loginMethods.findByProviderAndProviderUserId(account.provider(), account.providerUserId()).isPresent()) {
            throw new SceneException(ErrorCode.ALREADY_SIGNED_UP);
        }
        if (!Terms.allRequiredAgreed(agreed)) {
            throw new SceneException(ErrorCode.TERMS_NOT_AGREED);
        }
        if (users.existsByNicknameIgnoringCase(nickname)) {
            throw new SceneException(ErrorCode.NICKNAME_TAKEN);
        }

        User user = users.save(User.signUp(nickname, realName, bio));
        loginMethods.save(new LoginMethod(user, account.provider(), account.providerUserId()));
        Instant now = clock.instant();
        for (Terms terms : Terms.values()) {
            agreements.save(new TermsAgreement(user.getId(), terms, now));
        }
        if (deadlineAlert) {
            users.flush();
            notificationChoices.choose(user.getId(), NotificationCategory.SCRAP_DEADLINE, true);
        }
        return sessions.start(user, client);
    }
}
