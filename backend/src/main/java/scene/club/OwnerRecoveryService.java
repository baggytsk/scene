package scene.club;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.admin.AdminActions;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.RequiresServiceAdmin;
import scene.common.time.SceneTime;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;
import scene.user.UserStatus;

/**
 * 소유권 복구 (FN-51): 소유자가 정지 · 탈퇴 대기이거나 연락이 끊겼을 때 서비스 관리자가 소유자를 바꾼다.
 * 연락이 끊겼는지는 서버가 알 수 없으므로 소유자 상태로 막지 않고, 이유를 남긴다.
 *
 * <p>새 소유자는 운영진(동아리 관리 권한) 중에서. 운영진이 한 명도 없을 때만 활동 부원 전체에서 ({@link OwnerSuccession}과 같은 순서).
 * 이전 소유자는 지금 역할 그대로 부원으로 남는다.
 */
@Service
public class OwnerRecoveryService {

    private final JdbcClient jdbc;
    private final ManagerRoles managers;
    private final AdminActions actions;
    private final NotificationWriter notifications;
    private final Clock clock;

    OwnerRecoveryService(JdbcClient jdbc, ManagerRoles managers, AdminActions actions,
            NotificationWriter notifications, Clock clock) {
        this.jdbc = jdbc;
        this.managers = managers;
        this.actions = actions;
        this.notifications = notifications;
        this.clock = clock;
    }

    /** @param lastSeen 로그인 기록에 남은 마지막 날. 기록이 지워졌으면 없음 */
    public record RecoveryOwner(UUID userId, String nickname, UserStatus status, @Nullable LocalDate lastSeen) {
    }

    public record RecoveryCandidate(UUID userId, String nickname, String roleName) {
    }

    /** @param staffOnly 후보가 운영진뿐인가. 거짓이면 운영진이 없어 부원 전체 */
    public record OwnerRecovery(UUID clubId, String clubName, RecoveryOwner owner, boolean staffOnly,
            List<RecoveryCandidate> candidates) {
    }

    private record ClubRow(long id, String name, long ownerId) {
    }

    private record Candidate(long id, RecoveryCandidate view, boolean staff) {
    }

    @NoClubPermission("서비스 관리자의 소유권 복구")
    @RequiresServiceAdmin
    @Transactional(readOnly = true)
    public OwnerRecovery view(UUID clubId) {
        ClubRow club = club(clubId, "");
        RecoveryOwner owner = jdbc.sql("""
                        SELECT u.public_id, coalesce(m.nickname, u.nickname) AS nickname, u.status,
                               (SELECT max(s.refreshed_at) FROM login_sessions s WHERE s.user_id = u.id) AS last_seen
                        FROM users u JOIN club_memberships m ON m.user_id = u.id AND m.club_id = :club
                        WHERE u.id = :owner
                        """)
                .param("club", club.id())
                .param("owner", club.ownerId())
                .query((rs, n) -> {
                    Timestamp seen = rs.getTimestamp("last_seen");
                    return new RecoveryOwner(rs.getObject("public_id", UUID.class), rs.getString("nickname"),
                            UserStatus.valueOf(rs.getString("status")), seen == null ? null : SceneTime.date(seen.toInstant()));
                })
                .single();
        List<Candidate> candidates = candidates(club);
        return new OwnerRecovery(clubId, club.name(), owner, candidates.stream().anyMatch(Candidate::staff),
                candidates.stream().map(Candidate::view).toList());
    }

    /** @param seenOwner 화면에서 본 소유자. 그새 바뀌었으면 멈춘다 */
    @NoClubPermission("서비스 관리자의 소유권 복구")
    @RequiresServiceAdmin
    @Transactional
    public void recover(UUID clubId, long adminId, UUID newOwner, UUID seenOwner, String reason) {
        // 동아리 → 소속 → 회원 순으로 잠근다 (소유자 넘기기 · 탈퇴와 같은 방향)
        ClubRow club = club(clubId, " FOR UPDATE");
        UUID owner = jdbc.sql("SELECT public_id FROM users WHERE id = :owner")
                .param("owner", club.ownerId())
                .query(UUID.class)
                .single();
        if (!owner.equals(seenOwner)) {
            throw new SceneException(ErrorCode.CLUB_OWNER_CHANGED);
        }
        jdbc.sql("""
                        SELECT m.id FROM club_memberships m JOIN users u ON u.id = m.user_id
                        WHERE m.club_id = :club AND (m.user_id = :owner OR u.public_id = :next)
                        ORDER BY m.user_id FOR UPDATE OF m
                        """)
                .param("club", club.id())
                .param("owner", club.ownerId())
                .param("next", newOwner)
                .query(Long.class)
                .list();
        // 소속을 잡은 뒤에 고른다: 그 사이 나가거나 탈퇴를 신청한 사람은 빠진다
        List<Candidate> candidates = candidates(club);
        long next = candidates.stream()
                .filter(c -> c.view().userId().equals(newOwner))
                .findFirst()
                .orElseThrow(() -> new SceneException(ErrorCode.NEW_OWNER_NOT_ALLOWED))
                .id();

        Instant now = clock.instant();
        jdbc.sql("UPDATE clubs SET owner_user_id = :next, updated_at = :now WHERE id = :club")
                .param("next", next)
                .param("now", Timestamp.from(now))
                .param("club", club.id())
                .update();
        // 동아리 기록에는 처리한 관리자를 남기지 않는다 (화면은 'SCENE 운영팀'). 누가 · 왜는 admin_actions에
        jdbc.sql("""
                        INSERT INTO membership_history (club_id, user_id, action, created_at)
                        VALUES (:club, :next, 'OWNER_TRANSFERRED', :now)
                        """)
                .param("club", club.id())
                .param("next", next)
                .param("now", Timestamp.from(now))
                .update();
        managers.becameOwner(club.id(), next, null, now);
        actions.ownerRecovered(adminId, club.id(), club.ownerId(), next, reason, now);

        NotificationTarget target = NotificationTarget.club(club.id());
        notifications.write(List.of(next), NotificationType.CLUB_OWNER_ASSIGNED, target, null, null, now);
        List<Long> others = Stream.concat(Stream.of(club.ownerId()),
                        candidates.stream().filter(Candidate::staff).map(Candidate::id))
                .filter(id -> id != next)
                .distinct()
                .toList();
        notifications.write(others, NotificationType.CLUB_OWNER_CHANGED, target, next, null, now);
    }

    private ClubRow club(UUID clubId, String lock) {
        return jdbc.sql("SELECT id, name, owner_user_id FROM clubs WHERE public_id = :club AND deleted_at IS NULL" + lock)
                .param("club", clubId)
                .query((rs, n) -> new ClubRow(rs.getLong("id"), rs.getString("name"), rs.getLong("owner_user_id")))
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
    }

    /** 소유자를 뺀 활동 회원인 활동 부원. 운영진이 있으면 운영진만, 오래된 순 */
    private List<Candidate> candidates(ClubRow club) {
        List<Candidate> all = jdbc.sql("""
                        SELECT u.id, u.public_id, coalesce(m.nickname, u.nickname) AS nickname, r.name AS role_name,
                               EXISTS (SELECT 1 FROM club_role_permissions p
                                       WHERE p.role_id = m.role_id AND p.permission = 'CLUB_MANAGE') AS staff
                        FROM club_memberships m
                        JOIN users u ON u.id = m.user_id AND u.status = 'ACTIVE'
                        JOIN club_roles r ON r.id = m.role_id
                        WHERE m.club_id = :club AND m.status = 'ACTIVE' AND m.user_id <> :owner
                        ORDER BY m.joined_at, m.id
                        """)
                .param("club", club.id())
                .param("owner", club.ownerId())
                .query((rs, n) -> new Candidate(rs.getLong("id"), new RecoveryCandidate(rs.getObject("public_id", UUID.class),
                        rs.getString("nickname"), rs.getString("role_name")), rs.getBoolean("staff")))
                .list();
        List<Candidate> staff = all.stream().filter(Candidate::staff).toList();
        return staff.isEmpty() ? all : staff;
    }
}
