package scene.auth;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;
import scene.user.LoginProvider;

/**
 * 가입 토큰: 소셜 로그인은 됐지만 회원이 아직 없는 사람. 가입 API가 이것으로 어느 소셜 계정인지 안다.
 * 회원 공개 ID가 없으므로 Access 자리에서는 쓸 수 없다 (typ도 다르다).
 */
@Component
public class SignupTokens {

    public static final String TYPE = "signup+jwt";
    public static final Duration LIFETIME = Duration.ofMinutes(10);

    private static final String PROVIDER = "provider";
    private static final String PROVIDER_USER_ID = "pid";

    private final SignedTokens signed;

    SignupTokens(SignedTokens signed) {
        this.signed = signed;
    }

    SignedTokens.Signed issue(LoginProvider provider, String providerUserId) {
        return signed.sign(TYPE, LIFETIME, Map.of(PROVIDER, provider.name(), PROVIDER_USER_ID, providerUserId));
    }

    /** 유효하면 어느 소셜 계정인지 */
    public Optional<SocialAccount> read(String token) {
        return signed.read(TYPE, token).flatMap(claims -> {
            try {
                return Optional.of(new SocialAccount(LoginProvider.valueOf((String) claims.get(PROVIDER)),
                        (String) claims.get(PROVIDER_USER_ID)));
            } catch (RuntimeException e) {
                return Optional.empty();
            }
        }).filter(account -> account.providerUserId() != null);
    }

    public record SocialAccount(LoginProvider provider, String providerUserId) {
    }
}
