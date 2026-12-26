package scene.club;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;
import scene.photo.PhotoService;

/**
 * 소유자가 탈퇴를 마칠 때까지 동아리를 넘기지 못한 경우 (정지되어 직접 넘길 수 없는 소유자).
 * 서비스 관리자가 30일 안에 바꾸지 않으면 가장 오래된 운영진(동아리 관리 권한), 없으면 가장 오래된 부원에게 넘기고,
 * 혼자 남은 동아리는 지운다. 탈퇴가 끝없이 밀리지 않게 하는 마지막 안전판이다.
 */
@Component
public class OwnerSuccession {

    private final JdbcClient jdbc;
    private final ManagerRoles managers;
    private final PhotoService photos;
    private final NotificationWriter notifications;
    private final ApplicationEventPublisher events;

    OwnerSuccession(JdbcClient jdbc, ManagerRoles managers, PhotoService photos, NotificationWriter notifications,
            ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.managers = managers;
        this.photos = photos;
        this.notifications = notifications;
        this.events = events;
    }

    /** 부르는 쪽이 소속 · 회원 행을 잡기 전에 (동아리 → 소속 → 회원) */
    public List<Long> lockOwned(long userId) {
        return jdbc.sql("SELECT id FROM clubs WHERE owner_user_id = :user AND deleted_at IS NULL ORDER BY id FOR UPDATE")
                .param("user", userId)
                .query(Long.class)
                .list();
    }

    /** 넘길 활동 회원이 없는데 부원은 남아 있으면 그대로 둔다 (부르는 쪽이 다음 날 다시 한다) */
    public void handOver(List<Long> clubIds, long userId, Instant now) {
        for (long club : clubIds) {
            List<Long> next = jdbc.sql("""
                            SELECT m.user_id FROM club_memberships m
                            JOIN users u ON u.id = m.user_id AND u.status = 'ACTIVE'
                            WHERE m.club_id = :club AND m.status = 'ACTIVE' AND m.user_id <> :owner
                            ORDER BY EXISTS (SELECT 1 FROM club_role_permissions p
                                             WHERE p.role_id = m.role_id AND p.permission = 'CLUB_MANAGE') DESC,
                                     m.joined_at, m.id
                            LIMIT 1 FOR UPDATE OF m
                            """)
                    .param("club", club)
                    .param("owner", userId)
                    .query(Long.class)
                    .list();
            if (!next.isEmpty()) {
                transfer(club, userId, next.getFirst(), now);
            } else if (alone(club, userId)) {
                delete(club, userId, now);
            }
        }
    }

    private void transfer(long club, long from, long to, Instant now) {
        jdbc.sql("UPDATE clubs SET owner_user_id = :to, updated_at = :now WHERE id = :club")
                .param("to", to)
                .param("now", Timestamp.from(now))
                .param("club", club)
                .update();
        record(club, to, MembershipAction.OWNER_TRANSFERRED, from, now);
        managers.becameOwner(club, to, from, now);
        notifications.write(List.of(to), NotificationType.CLUB_OWNER_ASSIGNED, NotificationTarget.club(club), null,
                null, now);
    }

    private boolean alone(long club, long owner) {
        return jdbc.sql("""
                        SELECT NOT EXISTS (SELECT 1 FROM club_memberships
                                           WHERE club_id = :club AND status = 'ACTIVE' AND user_id <> :owner)
                        """)
                .param("club", club)
                .param("owner", owner)
                .query(Boolean.class)
                .single();
    }

    /** 소유자가 직접 지울 때와 같은 일 ({@link ClubMemberService#delete}) */
    private void delete(long club, long owner, Instant now) {
        photos.discardClubCover(club);
        jdbc.sql("""
                        UPDATE clubs SET deleted_at = :now, owner_user_id = NULL, owner_status = NULL,
                                         cover_photo_id = NULL, updated_at = :now
                        WHERE id = :club
                        """)
                .param("now", Timestamp.from(now))
                .param("club", club)
                .update();
        record(club, owner, MembershipAction.CLUB_DELETED, owner, now);
        events.publishEvent(new ClubDeleted(club, owner, now));
    }

    private void record(long club, long user, MembershipAction action, long actor, Instant now) {
        jdbc.sql("""
                        INSERT INTO membership_history (club_id, user_id, action, actor_user_id, created_at)
                        VALUES (:club, :user, :action, :actor, :now)
                        """)
                .param("club", club)
                .param("user", user)
                .param("action", action.name())
                .param("actor", actor)
                .param("now", Timestamp.from(now))
                .update();
    }
}
