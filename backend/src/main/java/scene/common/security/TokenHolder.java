package scene.common.security;

import java.util.List;
import java.util.UUID;
import org.springframework.security.authentication.AbstractAuthenticationToken;

/**
 * 토큰에서 꺼낸 "누구인지"만 담은 미완성 인증. {@link MemberStatusFilter}가 DB로 상태를 확인해
 * {@link SceneAuthentication}으로 바꾼다. 이 상태로는 어떤 권한도 없다.
 *
 * <p>테스트 도우미도 이것을 넣어서, 테스트 회원도 상태 확인을 실제로 거친다.
 */
public final class TokenHolder extends AbstractAuthenticationToken {

    private final UUID userPublicId;
    private final UUID sessionPublicId;

    public TokenHolder(UUID userPublicId, UUID sessionPublicId) {
        super(List.of());
        this.userPublicId = userPublicId;
        this.sessionPublicId = sessionPublicId;
        setAuthenticated(false);
    }

    public UUID userPublicId() {
        return userPublicId;
    }

    /** 이 토큰이 나온 로그인 세션. 회원 상태 필터가 끊겼는지 본다 */
    public UUID sessionPublicId() {
        return sessionPublicId;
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
