package scene.club;

import java.sql.Timestamp;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 매니저 역할(한 사람만 쓰는 역할) 치우기. 매니저가 끝나는 모든 길이 이것을 부른다.
 * 순서: 소속의 역할을 먼저 바꾸고 → 이력을 쓰고 → 역할을 지운다. JPA로 바꿨다면 먼저 flush.
 */
@Component
class ManagerRoles {

    private final JdbcClient jdbc;

    ManagerRoles(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 다른 역할을 받았거나 소속이 끝난 뒤. 매니저가 아니었으면 아무것도 하지 않는다 */
    void remove(long clubId, long userId) {
        jdbc.sql("DELETE FROM club_roles WHERE club_id = :club AND member_user_id = :user")
                .param("club", clubId)
                .param("user", userId)
                .update();
    }

    /** 탈퇴를 마칠 때: 모든 동아리의 매니저 역할을 지우고, 역할 기록에서 이 사람을 뺀다 */
    void removeAll(long userId) {
        jdbc.sql("DELETE FROM club_roles WHERE member_user_id = :user").param("user", userId).update();
        jdbc.sql("UPDATE club_role_history SET member_user_id = NULL WHERE member_user_id = :user")
                .param("user", userId)
                .update();
    }

    /**
     * 소유자가 된 매니저는 가입 기본 역할로 옮긴다. 소유자를 다시 넘겨도 옛 권한이 돌아오지 않는다.
     * 소속 행은 부르는 쪽이 잡고 있다.
     *
     * @param actorId 넘긴 사람. 서비스 관리자가 바꿨으면 없음
     */
    void becameOwner(long clubId, long userId, @Nullable Long actorId, Instant now) {
        jdbc.sql("""
                        WITH manager AS (
                            SELECT r.id, r.name, c.default_join_role_id AS next_id, j.name AS next_name
                            FROM club_roles r
                            JOIN clubs c ON c.id = r.club_id
                            JOIN club_roles j ON j.id = c.default_join_role_id
                            JOIN club_memberships m ON m.club_id = r.club_id AND m.user_id = r.member_user_id
                                                   AND m.role_id = r.id
                            WHERE r.club_id = :club AND r.member_user_id = :user),
                        moved AS (
                            UPDATE club_memberships m SET role_id = manager.next_id, updated_at = :now
                            FROM manager WHERE m.club_id = :club AND m.user_id = :user AND m.role_id = manager.id)
                        INSERT INTO membership_history (club_id, user_id, action, actor_user_id, from_role_id, to_role_id,
                                                        from_role_name, to_role_name, created_at)
                        SELECT :club, :user, 'ROLE_CHANGED', CAST(:actor AS bigint), id, next_id, name, next_name, :now
                        FROM manager
                        """)
                .param("club", clubId)
                .param("user", userId)
                .param("actor", actorId)
                .param("now", Timestamp.from(now))
                .update();
        remove(clubId, userId);
    }
}
