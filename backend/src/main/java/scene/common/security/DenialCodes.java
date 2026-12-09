package scene.common.security;

import org.jspecify.annotations.Nullable;
import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import scene.common.error.ErrorCode;

/**
 * 거부 응답의 code를 정하는 함수 하나. 필터 단계(401 · 403 처리기)와 메서드 단계(전역 처리기)가 같이 쓴다.
 *
 * <p>순서: 누구인지 모름 → 401 UNAUTHORIZED / 정지 → ACCOUNT_SUSPENDED / 탈퇴 대기 → WITHDRAWAL_PENDING /
 * 나머지 → FORBIDDEN. 규칙에 없는 경로도 FORBIDDEN이라, 로그인한 사람이 두 응답을 비교해 어떤 경로가 있는지 알 수 없다.
 */
public final class DenialCodes {

    private static final AuthenticationTrustResolver TRUST = new AuthenticationTrustResolverImpl();

    private DenialCodes() {
    }

    public static ErrorCode forCurrentUser() {
        return of(SecurityContextHolder.getContext().getAuthentication());
    }

    static ErrorCode of(@Nullable Authentication authentication) {
        if (!(authentication instanceof SceneAuthentication member) || TRUST.isAnonymous(authentication)) {
            return ErrorCode.UNAUTHORIZED;
        }
        return switch (member.status()) {
            case SUSPENDED -> ErrorCode.ACCOUNT_SUSPENDED;
            case WITHDRAWAL_PENDING -> ErrorCode.WITHDRAWAL_PENDING;
            default -> ErrorCode.FORBIDDEN;
        };
    }

    /** 로그용: 회원 ID(내부) 또는 anonymous */
    public static String describeCurrentUser() {
        return SecurityContextHolder.getContext().getAuthentication() instanceof SceneAuthentication member
                ? "user=" + member.userId()
                : "anonymous";
    }
}
