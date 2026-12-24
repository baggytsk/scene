package scene.event;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.SceneAuthentication;

/**
 * {@link RequiresEventManager}가 부르는 검사 (빈 이름 {@code eventAccess}). 질의 하나로 행사 · 주최 · 지금의 권한을 읽는다.
 * 개인 행사 = 등록한 사람, 동아리 행사 = 지우지 않은 주최 동아리의 활동 부원 중 소유자 또는 {@code CLUB_MANAGE}.
 * 모은 행사 = 올린 사람이 아니라 지금의 서비스 관리자 모두.
 * 회원이 활동 상태인지는 경로 규칙이 이미 봤다.
 */
@Component("eventAccess")
class EventAccess {

    private final JdbcClient jdbc;

    EventAccess(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean manages(@Nullable Authentication authentication, @Nullable UUID eventId) {
        if (!(authentication instanceof SceneAuthentication user)) {
            return false;
        }
        if (eventId == null) {
            throw new SceneException(ErrorCode.EVENT_NOT_FOUND);
        }
        return find("e.public_id = :event", eventId, user.userId())
                .orElseThrow(() -> new SceneException(ErrorCode.EVENT_NOT_FOUND));
    }

    /** 상세의 '행사 관리' 표시용. 내부 ID로 (지운 행사는 거짓) */
    boolean manages(long eventId, long userId) {
        return find("e.id = :event", eventId, userId).orElse(false);
    }

    /**
     * 지금 이 행사를 관리하는 활동 회원 (댓글 알림 · '주최' 표시). 개인 행사 = 등록한 사람,
     * 동아리 행사 = 지우지 않은 주최 동아리의 활동 부원 중 소유자 · {@code CLUB_MANAGE}. 지운 동아리 행사 · 모은 행사는 없음
     */
    Set<Long> managers(long eventId) {
        return new HashSet<>(jdbc.sql("""
                        SELECT e.created_by_user_id AS user_id
                        FROM events e JOIN users u ON u.id = e.created_by_user_id AND u.status = 'ACTIVE'
                        WHERE e.id = :event AND e.host_club_id IS NULL AND e.host_name IS NULL
                        UNION
                        SELECT m.user_id
                        FROM events e
                        JOIN clubs c ON c.id = e.host_club_id AND c.deleted_at IS NULL
                        JOIN club_memberships m ON m.club_id = c.id AND m.status = 'ACTIVE'
                        JOIN users u ON u.id = m.user_id AND u.status = 'ACTIVE'
                        WHERE e.id = :event
                          AND (c.owner_user_id = m.user_id
                               OR EXISTS (SELECT 1 FROM club_role_permissions p
                                          WHERE p.role_id = m.role_id AND p.permission = 'CLUB_MANAGE'))
                        """)
                .param("event", eventId)
                .query(Long.class)
                .list());
    }

    private Optional<Boolean> find(String condition, Object eventId, long userId) {
        return jdbc.sql("""
                        SELECT CASE WHEN e.host_name IS NOT NULL
                                         THEN EXISTS (SELECT 1 FROM service_admins a WHERE a.user_id = :user)
                                    WHEN e.host_club_id IS NULL THEN e.created_by_user_id = :user
                                    ELSE c.deleted_at IS NULL AND m.user_id IS NOT NULL
                                         AND (c.owner_user_id = :user
                                              OR EXISTS (SELECT 1 FROM club_role_permissions p
                                                         WHERE p.role_id = m.role_id AND p.permission = 'CLUB_MANAGE'))
                               END AS manages
                        FROM events e
                        LEFT JOIN clubs c ON c.id = e.host_club_id
                        LEFT JOIN club_memberships m
                               ON m.club_id = c.id AND m.user_id = :user AND m.status = 'ACTIVE'
                        WHERE %s AND e.deleted_at IS NULL
                        """.formatted(condition))
                .param("event", eventId)
                .param("user", userId)
                .query(Boolean.class)
                .optional();
    }
}
