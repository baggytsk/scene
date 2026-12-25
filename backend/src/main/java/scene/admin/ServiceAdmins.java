package scene.admin;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.RequiresServiceAdmin;
import scene.photo.PhotoKeys;
import scene.photo.PhotoUrls;

/** 서비스 관리자 추가 · 빼기 (FN-51). 권한은 요청마다 DB에서 읽으므로 빼면 다음 요청부터 막힌다 */
@Service
public class ServiceAdmins {

    private final JdbcClient jdbc;
    private final AdminActions actions;
    private final PhotoUrls photoUrls;
    private final Clock clock;

    ServiceAdmins(JdbcClient jdbc, AdminActions actions, PhotoUrls photoUrls, Clock clock) {
        this.jdbc = jdbc;
        this.actions = actions;
        this.photoUrls = photoUrls;
        this.clock = clock;
    }

    /** @param grantedBy 처음 관리자는 운영 절차로 넣어 비어 있다 */
    public record ServiceAdminItem(UUID userId, String nickname, @Nullable String grantedBy, Instant grantedAt) {
    }

    public record ServiceAdminList(List<ServiceAdminItem> items) {
    }

    /** 넣기 전에 그 사람이 맞는지 볼 것 */
    public record ServiceAdminCandidate(UUID userId, String nickname, @Nullable String photoUrl, List<String> clubs,
            Instant joinedAt, boolean serviceAdmin) {
    }

    /** 넣은 순 */
    @RequiresServiceAdmin
    @Transactional(readOnly = true)
    public ServiceAdminList list() {
        return new ServiceAdminList(jdbc.sql("""
                        SELECT u.public_id, u.nickname, g.nickname AS granted_by, a.created_at
                        FROM service_admins a
                        JOIN users u ON u.id = a.user_id
                        LEFT JOIN users g ON g.id = a.granted_by_user_id
                        ORDER BY a.created_at, a.user_id
                        """)
                .query((rs, n) -> new ServiceAdminItem(rs.getObject("public_id", UUID.class), rs.getString("nickname"),
                        rs.getString("granted_by"), rs.getTimestamp("created_at").toInstant()))
                .list());
    }

    /** 닉네임이 정확히 같은 활동 회원 한 명. 일부만 쳐서 회원 명단을 훑지 못하게 한다 */
    @RequiresServiceAdmin
    @Transactional(readOnly = true)
    public ServiceAdminCandidate candidate(String nickname) {
        return jdbc.sql("""
                        SELECT u.public_id, u.nickname, p.public_id AS photo, u.created_at,
                               ARRAY(SELECT c.name FROM club_memberships m JOIN clubs c ON c.id = m.club_id
                                     WHERE m.user_id = u.id AND m.status = 'ACTIVE' ORDER BY m.joined_at, m.id) AS clubs,
                               EXISTS (SELECT 1 FROM service_admins a WHERE a.user_id = u.id) AS service_admin
                        FROM users u LEFT JOIN photos p ON p.id = u.profile_photo_id
                        WHERE lower(u.nickname COLLATE "C") = lower(:nickname COLLATE "C") AND u.status = 'ACTIVE'
                        """)
                .param("nickname", nickname)
                .query((rs, n) -> {
                    UUID photo = rs.getObject("photo", UUID.class);
                    return new ServiceAdminCandidate(rs.getObject("public_id", UUID.class), rs.getString("nickname"),
                            photo == null ? null : photoUrls.published(photo, PhotoKeys.Variant.THUMB),
                            List.of((String[]) rs.getArray("clubs").getArray()), rs.getTimestamp("created_at").toInstant(),
                            rs.getBoolean("service_admin"));
                })
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.USER_NOT_FOUND));
    }

    /** 이미 관리자면 그대로 */
    @RequiresServiceAdmin
    @Transactional
    public void grant(long adminId, UUID userId) {
        lockAdmins(adminId);
        long subject = jdbc.sql("SELECT id FROM users WHERE public_id = :user AND status = 'ACTIVE' FOR NO KEY UPDATE")
                .param("user", userId)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.USER_NOT_FOUND));
        Instant now = clock.instant();
        int added = jdbc.sql("""
                        INSERT INTO service_admins (user_id, granted_by_user_id, created_at) VALUES (:user, :admin, :now)
                        ON CONFLICT (user_id) DO NOTHING
                        """)
                .param("user", subject)
                .param("admin", adminId)
                .param("now", Timestamp.from(now))
                .update();
        if (added == 1) {
            actions.adminChanged(true, adminId, subject, now);
        }
    }

    /** 나를 빼는 것도 된다. 이미 관리자가 아니면 그대로. 빼고 나면 활동 중인 관리자가 없을 때는 막는다 */
    @RequiresServiceAdmin
    @Transactional
    public void revoke(long adminId, UUID userId) {
        lockAdmins(adminId);
        Long subject = jdbc.sql("""
                        SELECT a.user_id FROM service_admins a JOIN users u ON u.id = a.user_id WHERE u.public_id = :user
                        """)
                .param("user", userId)
                .query(Long.class)
                .optional()
                .orElse(null);
        if (subject == null) {
            return;
        }
        int left = jdbc.sql("""
                        SELECT count(*) FROM service_admins a JOIN users u ON u.id = a.user_id
                        WHERE u.status = 'ACTIVE' AND a.user_id <> :user
                        """)
                .param("user", subject)
                .query(Integer.class)
                .single();
        if (left == 0) {
            throw new SceneException(ErrorCode.LAST_SERVICE_ADMIN);
        }
        jdbc.sql("DELETE FROM service_admins WHERE user_id = :user").param("user", subject).update();
        actions.adminChanged(false, adminId, subject, clock.instant());
    }

    /** 관리자 행을 모두 잡아 한 줄로 세운다. 기다리는 사이 내가 빠졌으면 멈춘다 (서로를 동시에 빼는 경우) */
    private void lockAdmins(long adminId) {
        List<Long> admins = jdbc.sql("SELECT user_id FROM service_admins ORDER BY user_id FOR UPDATE").query(Long.class).list();
        if (!admins.contains(adminId)) {
            throw new SceneException(ErrorCode.FORBIDDEN);
        }
    }
}
