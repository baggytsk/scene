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
 * 메서드 보안은 서비스 트랜잭션 바깥에서 돌므로 이 질의도 따로 돈다. 그 사이 권한이 빠질 수 있어,
 * 바꾸는 쓰기는 동아리 행을 잡은 뒤 {@link #recheck}로 다시 본다.
 */
@Component("clubAccess")
public class ClubAccess {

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

    /**
     * 트랜잭션 안에서 동아리 행을 잡은 뒤 다시 본다. 권한 바꾸기는 동아리 행을 혼자 잡으므로 여기서 본 값이 끝까지 간다.
     * 나가기 · 강퇴는 동아리 행을 함께 잡으므로 내 소속 행도 {@code FOR SHARE}로 잡는다.
     */
    public void recheck(long clubId, long userId, ClubPermission permission) {
        if (!lockMember(clubId, userId, permission)) {
            throw new SceneException(ErrorCode.FORBIDDEN);
        }
    }

    /** {@link #recheck}와 같이 잡되 권한이 있는지만 돌려준다 (본인이면 권한 없이도 되는 쓰기). 부원이 아니면 403 */
    public boolean lockMember(long clubId, long userId, ClubPermission permission) {
        return jdbc.sql("""
                        SELECT c.owner_user_id = m.user_id
                               OR EXISTS (SELECT 1 FROM club_role_permissions p
                                          WHERE p.role_id = m.role_id AND p.permission = :permission)
                        FROM club_memberships m
                        JOIN users u ON u.id = m.user_id AND u.status = 'ACTIVE'
                        JOIN clubs c ON c.id = m.club_id
                        WHERE m.club_id = :club AND m.user_id = :user AND m.status = 'ACTIVE'
                        FOR SHARE OF m
                        """)
                .param("club", clubId)
                .param("user", userId)
                .param("permission", permission.name())
                .query(Boolean.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.FORBIDDEN));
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
