package scene.club;

import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.code.Region;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.RequiresServiceAdmin;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;

/**
 * 동아리 이름 바꾸기와 같은 이름 확인. 다른 동아리처럼 보이게 바꿨다가 되돌리는 것을 막으려고
 * 소유자는 30일에 한 번이고 모두 기록한다. 서비스 관리자가 바로잡는 것은 횟수에 들어가지 않는다.
 */
@Service
public class ClubNameService {

    static final Duration COOLDOWN = Duration.ofDays(30);
    private static final int MAX_SIMILAR = 3;
    private static final int RECENT = 5;

    private final ClubRepository clubs;
    private final ClubQueryService query;
    private final NotificationWriter notifications;
    private final EntityManager em;
    private final JdbcClient jdbc;
    private final Clock clock;

    ClubNameService(ClubRepository clubs, ClubQueryService query, NotificationWriter notifications, EntityManager em,
            JdbcClient jdbc, Clock clock) {
        this.clubs = clubs;
        this.query = query;
        this.notifications = notifications;
        this.em = em;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record SameNameClub(UUID clubId, String name, @Nullable String schoolName, Region region) {
    }

    /**
     * @param taken   같은 학교에 있어 쓸 수 없는 이름
     * @param similar 다른 학교 · 크루의 같은 이름. 쓸 수 있지만 알린다
     */
    public record NameCheck(boolean taken, List<SameNameClub> similar) {
    }

    /** @param byAdmin 서비스 관리자가 바꿨나. 그때만 이유가 있다 (1년 뒤 비움) */
    public record NameChange(String before, String after, @Nullable String actorNickname, boolean byAdmin,
            @Nullable String reason, Instant createdAt) {
    }

    public record ClubNames(String name, List<NameChange> changes) {
    }

    /** 띄어쓰기와 대소문자를 빼고 이름 전체가 같은 동아리. 막는 기준(clubs_school_name_key)과 같다 */
    @NoClubPermission("만들기 전의 이름 확인")
    @Transactional(readOnly = true)
    public NameCheck check(String name, @Nullable UUID schoolId, @Nullable UUID exceptClubId) {
        record Same(boolean sameSchool, SameNameClub club) {
        }
        List<Same> found = jdbc.sql("""
                        SELECT c.public_id, c.name, c.region, s.name AS school_name,
                               coalesce(s.public_id = CAST(:school AS uuid), false) AS same_school
                        FROM clubs c LEFT JOIN schools s ON s.id = c.school_id
                        WHERE c.deleted_at IS NULL AND c.public_id IS DISTINCT FROM CAST(:except AS uuid)
                          AND lower(regexp_replace(c.name, '\\s', '', 'g') COLLATE "C")
                              = lower(regexp_replace(:name, '\\s', '', 'g') COLLATE "C")
                        ORDER BY same_school DESC, c.id LIMIT :limit
                        """)
                .param("school", schoolId == null ? null : schoolId.toString())
                .param("except", exceptClubId == null ? null : exceptClubId.toString())
                .param("name", name)
                .param("limit", MAX_SIMILAR + 1)
                .query((rs, n) -> new Same(rs.getBoolean("same_school"),
                        new SameNameClub(rs.getObject("public_id", UUID.class), rs.getString("name"),
                                rs.getString("school_name"), Region.valueOf(rs.getString("region")))))
                .list();
        return new NameCheck(found.stream().anyMatch(Same::sameSchool),
                found.stream().filter(s -> !s.sameSchool()).map(Same::club).limit(MAX_SIMILAR).toList());
    }

    /** 소유자만, 30일에 한 번. 지금과 같은 이름이면 아무것도 하지 않는다 */
    @RequiresClubMember
    @Transactional
    public ClubPreview rename(UUID clubId, long userId, String name) {
        Club club = locked(clubId);
        if (club.getOwnerUserId() != userId) {
            throw new SceneException(ErrorCode.FORBIDDEN);
        }
        if (!club.getName().equals(name)) {
            Instant now = clock.instant();
            Instant last = jdbc.sql("""
                            SELECT max(created_at) FROM club_name_history WHERE club_id = :club AND NOT by_admin
                            """)
                    .param("club", club.getId())
                    .query((rs, n) -> java.util.Optional.ofNullable(rs.getTimestamp(1)).map(Timestamp::toInstant))
                    .single()
                    .orElse(null);
            if (last != null && last.plus(COOLDOWN).isAfter(now)) {
                throw new SceneException(ErrorCode.CLUB_NAME_CHANGE_TOO_SOON,
                        Map.of("changeableAt", last.plus(COOLDOWN).toString()));
            }
            change(club, name, userId, null, now);
        }
        return query.preview(clubId, userId);
    }

    /** @param seenName 화면에서 본 이름. 그새 바뀌었으면 멈춘다 */
    @NoClubPermission("서비스 관리자의 이름 바로잡기")
    @RequiresServiceAdmin
    @Transactional
    public void force(UUID clubId, long adminId, String name, String seenName, String reason) {
        Club club = locked(clubId);
        if (!club.getName().equals(seenName)) {
            throw new SceneException(ErrorCode.CLUB_NAME_CHANGED);
        }
        if (!club.getName().equals(name)) {
            change(club, name, adminId, reason, clock.instant());
        }
    }

    @NoClubPermission("서비스 관리자가 보는 이름 기록")
    @RequiresServiceAdmin
    @Transactional(readOnly = true)
    public ClubNames recent(UUID clubId) {
        Club club = clubs.findByPublicIdAndDeletedAtIsNull(clubId)
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
        return new ClubNames(club.getName(), jdbc.sql("""
                        SELECT h.name_before, h.name_after, h.by_admin, h.reason, h.created_at, u.nickname
                        FROM club_name_history h JOIN users u ON u.id = h.actor_user_id
                        WHERE h.club_id = :club ORDER BY h.id DESC LIMIT :limit
                        """)
                .param("club", club.getId())
                .param("limit", RECENT)
                .query((rs, n) -> new NameChange(rs.getString("name_before"), rs.getString("name_after"),
                        rs.getString("nickname"), rs.getBoolean("by_admin"), rs.getString("reason"),
                        rs.getTimestamp("created_at").toInstant()))
                .list());
    }

    /** 이유가 있으면 관리자가 바꾼 것 */
    private void change(Club club, String name, long actorId, @Nullable String reason, Instant now) {
        if (club.getSchoolId() != null
                && clubs.existsActiveNameInSchool(club.getSchoolId(), name, club.getId())) {
            throw new SceneException(ErrorCode.CLUB_NAME_TAKEN);
        }
        jdbc.sql("""
                        INSERT INTO club_name_history (club_id, name_before, name_after, actor_user_id, by_admin, reason, created_at)
                        VALUES (:club, :before, :after, :actor, :admin, :reason, :now)
                        """)
                .param("club", club.getId())
                .param("before", club.getName())
                .param("after", name)
                .param("actor", actorId)
                .param("admin", reason != null)
                .param("reason", reason)
                .param("now", Timestamp.from(now))
                .update();
        club.rename(name);
        em.flush();
        List<Long> members = jdbc.sql("""
                        SELECT m.user_id FROM club_memberships m JOIN users u ON u.id = m.user_id AND u.status = 'ACTIVE'
                        WHERE m.club_id = :club AND m.status = 'ACTIVE' AND m.user_id <> :actor ORDER BY m.user_id
                        """)
                .param("club", club.getId())
                .param("actor", actorId)
                .query(Long.class)
                .list();
        notifications.write(members, NotificationType.CLUB_RENAMED, NotificationTarget.club(club.getId()), null, actorId,
                now);
    }

    private Club locked(UUID clubId) {
        return clubs.findForUpdateByPublicIdAndDeletedAtIsNull(clubId)
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
    }
}
