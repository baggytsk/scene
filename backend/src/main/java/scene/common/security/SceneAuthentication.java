package scene.common.security;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import scene.user.UserStatus;

/**
 * 인증을 마친 회원. 상태는 이 요청에서 DB로 읽은 값이다.
 * 컨트롤러 · 서비스는 {@link #userId()}로 회원을 안다 (엔티티를 넘기지 않는다).
 */
public final class SceneAuthentication extends AbstractAuthenticationToken {

    private final long userId;
    private final UUID userPublicId;
    private final UserStatus status;
    private final long sessionId;
    private final boolean serviceAdmin;

    SceneAuthentication(long userId, UUID userPublicId, UserStatus status, long sessionId, boolean serviceAdmin) {
        super(authorities(status, serviceAdmin));
        this.userId = userId;
        this.userPublicId = userPublicId;
        this.status = status;
        this.sessionId = sessionId;
        this.serviceAdmin = serviceAdmin && status == UserStatus.ACTIVE;
        setAuthenticated(true);
    }

    /** 서비스 관리자 권한은 활동 회원일 때만 (정지 · 탈퇴 대기 관리자는 일반 회원과 같다) */
    private static List<GrantedAuthority> authorities(UserStatus status, boolean serviceAdmin) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        authorities.add(SceneAuthorities.of(status));
        if (serviceAdmin && status == UserStatus.ACTIVE) {
            authorities.add(new SimpleGrantedAuthority(SceneAuthorities.SERVICE_ADMIN));
        }
        return authorities;
    }

    /** 활동 회원인 서비스 관리자 */
    public boolean serviceAdmin() {
        return serviceAdmin;
    }

    public long userId() {
        return userId;
    }

    public UUID userPublicId() {
        return userPublicId;
    }

    /** 이 요청의 로그인 세션 (login_sessions.id). 기기마다 하나라 푸시 기기를 가리킨다 */
    public long sessionId() {
        return sessionId;
    }

    public UserStatus status() {
        return status;
    }

    @Override
    public Object getCredentials() {
        return "";
    }

    @Override
    public Object getPrincipal() {
        return userPublicId;
    }
}
