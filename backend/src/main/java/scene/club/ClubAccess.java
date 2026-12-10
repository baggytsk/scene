package scene.club;

import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.SceneAuthentication;

/**
 * {@link RequiresClubMember} · {@link RequiresClubPermission}이 부르는 검사 (빈 이름 {@code clubAccess}).
 * 질의 하나로: 지우지 않은 동아리 · 활동 회원 · 활동 멤버십 → 소유자면 통과, 아니면 역할의 권한.
 * 메서드 보안은 서비스 트랜잭션 바깥에서 돌므로 이 질의도 따로 돈다.
 */
@Component("clubAccess")
class ClubAccess {

    private final JdbcClient jdbc;

    ClubAccess(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean member(@Nullable Authentication authentication, @Nullable UUID clubId) {
        return check(authentication, clubId, null);
    }

    public boolean has(@Nullable Authentication authentication, @Nullable UUID clubId, String permission) {
        return check(authentication, clubId, ClubPermission.valueOf(permission));
    }

    private boolean check(@Nullable Authentication authentication, @Nullable UUID clubId,
            @Nullable ClubPermission permission) {
        if (!(authentication instanceof SceneAuthentication user)) {
            return false;
        }
        if (clubId == null) {
            throw new SceneException(ErrorCode.CLUB_NOT_FOUND);
        }
        Access access = jdbc.sql("""
                        SELECT u.id IS NOT NULL AS member,
                               c.owner_user_id = :user AS owner,
                               EXISTS (SELECT 1 FROM club_role_permissions p
                                       WHERE p.role_id = m.role_id AND p.permission = :permission) AS permitted
                        FROM clubs c
                        LEFT JOIN club_memberships m
                               ON m.club_id = c.id AND m.user_id = :user AND m.status = 'ACTIVE'
                        LEFT JOIN users u ON u.id = m.user_id AND u.status = 'ACTIVE'
                        WHERE c.public_id = :club AND c.deleted_at IS NULL
                        """)
                .param("user", user.userId())
                .param("club", clubId)
                .param("permission", permission == null ? "" : permission.name())
                .query(Access.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
        if (!access.member()) {
            return false;
        }
        return permission == null || access.owner() || access.permitted();
    }

    private record Access(boolean member, boolean owner, boolean permitted) {
    }
}
