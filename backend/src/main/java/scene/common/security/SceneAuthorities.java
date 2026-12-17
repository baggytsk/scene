package scene.common.security;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import scene.user.UserStatus;

/**
 * 회원 상태 → 권한 이름. 경로 규칙은 이 이름으로 쓴다.
 * 상태는 토큰이 아니라 매 요청 DB에서 읽은 값이다 ({@link MemberStatusFilter}).
 */
public final class SceneAuthorities {

    /** 활동 회원 */
    public static final String ACTIVE = "STATUS_ACTIVE";
    /** 탈퇴 신청 뒤 30일. 복구 · 로그아웃 · 내 정보 보기만 */
    public static final String WITHDRAWAL_PENDING = "STATUS_WITHDRAWAL_PENDING";
    /** 이용 정지. 로그아웃 · 내 정보 보기(정지 사유 · 기간)만 */
    public static final String SUSPENDED = "STATUS_SUSPENDED";
    /** 서비스 관리자 (FN-51). 활동 회원이고 service_admins에 있을 때만. {@code /admin/**}과 {@link RequiresServiceAdmin} */
    public static final String SERVICE_ADMIN = "SERVICE_ADMIN";

    private SceneAuthorities() {
    }

    static SimpleGrantedAuthority of(UserStatus status) {
        return new SimpleGrantedAuthority(switch (status) {
            case ACTIVE -> ACTIVE;
            case WITHDRAWAL_PENDING -> WITHDRAWAL_PENDING;
            case SUSPENDED -> SUSPENDED;
            case WITHDRAWN -> throw new IllegalArgumentException("탈퇴 완료 회원은 인증하지 않는다");
        });
    }
}
