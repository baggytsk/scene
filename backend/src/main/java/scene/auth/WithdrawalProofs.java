package scene.auth;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import scene.user.LoginProvider;

/**
 * 탈퇴 직전에 다시 로그인했다는 증거 (카카오 · 구글). 앱은 1분짜리 일회용 코드, 웹은 5분짜리 서명 쿠키.
 * 어느 소셜 계정으로 확인했는지만 알려 준다. 로그인한 회원의 것인지는 탈퇴 신청이 비교한다.
 */
@Service
public class WithdrawalProofs {

    static final String COOKIE_TYPE = "withdrawal-proof+jwt";
    static final Duration COOKIE_LIFETIME = Duration.ofMinutes(5);
    private static final String PROVIDER = "pv";
    private static final String PROVIDER_USER_ID = "pid";

    private final ExchangeCodes codes;
    private final SignedTokens signed;

    WithdrawalProofs(ExchangeCodes codes, SignedTokens signed) {
        this.codes = codes;
        this.signed = signed;
    }

    String appCode(String codeChallenge, LoginProvider provider, String providerUserId) {
        return codes.create(ExchangeCodes.Purpose.WITHDRAWAL, codeChallenge, provider, providerUserId);
    }

    String webCookie(LoginProvider provider, String providerUserId) {
        return signed.sign(COOKIE_TYPE, COOKIE_LIFETIME, 
                Map.of(PROVIDER, provider.name(), PROVIDER_USER_ID, providerUserId)).token();
    }

    /** 따로 확정한다: 뒤에서 탈퇴가 거절돼도 한 번 쓴 코드는 되살아나지 않는다 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<SignupTokens.SocialAccount> fromApp(String code, String codeVerifier) {
        return codes.take(ExchangeCodes.Purpose.WITHDRAWAL, code)
                .filter(entry -> Pkce.matches(codeVerifier, entry.codeChallenge()))
                .map(entry -> new SignupTokens.SocialAccount(entry.provider(), entry.providerUserId()));
    }

    /** 만료는 쿠키 수명이 아니라 서명 안의 시각으로 본다 */
    public Optional<SignupTokens.SocialAccount> fromWeb(@Nullable String cookie) {
        return cookie == null || cookie.isEmpty() ? Optional.empty()
                : signed.read(COOKIE_TYPE, cookie)
                        .filter(claims -> claims.get(PROVIDER) != null)
                        .map(claims -> new SignupTokens.SocialAccount(LoginProvider.valueOf((String) claims.get(PROVIDER)),
                                (String) claims.get(PROVIDER_USER_ID)));
    }
}
