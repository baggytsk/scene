package scene.club;

import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.code.Genre;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;
import scene.photo.PhotoKeys;
import scene.photo.PhotoPurpose;
import scene.photo.PhotoService;
import scene.photo.PhotoUrls;
import scene.user.User;
import scene.user.UserPositions;
import scene.user.UserRepository;

/** 부원 목록 · 내 동아리 프로필 (FN-2 · 1) · 동아리 삭제 (FN-2) */
@Service
public class ClubMemberService {

    private static final String CHECK_OWNER = "SET CONSTRAINTS clubs_owner_membership_fkey IMMEDIATE";
    private static final String DEFER_OWNER = "SET CONSTRAINTS clubs_owner_membership_fkey DEFERRED";

    private final ClubRepository clubs;
    private final ClubMembershipRepository memberships;
    private final MembershipHistoryRepository history;
    private final PhotoService photos;
    private final PhotoUrls photoUrls;
    private final EntityManager em;
    private final JdbcClient jdbc;
    private final ClubAccess access;
    private final NotificationWriter notifications;
    private final UserRepository users;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    ClubMemberService(ClubRepository clubs, ClubMembershipRepository memberships,
            MembershipHistoryRepository history, PhotoService photos, PhotoUrls photoUrls, EntityManager em,
            JdbcClient jdbc, ClubAccess access, NotificationWriter notifications, UserRepository users, Clock clock,
            ApplicationEventPublisher events) {
        this.clubs = clubs;
        this.memberships = memberships;
        this.history = history;
        this.photos = photos;
        this.photoUrls = photoUrls;
        this.em = em;
        this.jdbc = jdbc;
        this.access = access;
        this.notifications = notifications;
        this.users = users;
        this.clock = clock;
        this.events = events;
    }

    /**
     * 부원 한 줄. 닉네임 · 소개 · 사진은 동아리 값 → 전역 값. 동아리 사진 주소는 최대 12분 뒤 만료된다.
     * 실명은 보는 사람이 소유자이거나 '부원 · 역할 관리' 권한자일 때만 (아니면 필드째 빠진다, ADR-001).
     * 장르는 회원이 처음 고른 하나(주 장르)만, 운영진에게도 같다. 나머지 장르와 전공 여부, 입부 연도는 본인만 보는 값이라 싣지 않는다.
     * 매니저의 권한도 같은 사람에게만: 역할 목록에 없는 역할이라, 내가 고칠 수 있는 부원인지 앱이 이것으로 안다.
     */
    public record Member(UUID userId, String nickname, @Nullable String profilePhotoThumbUrl, @Nullable String bio,
            MembershipQueryService.RoleRef role, boolean owner, @Nullable Instant joinedAt,
            @Nullable String realName, @Nullable List<ClubPermission> managerPermissions,
            @Nullable Integer cohort, List<Genre> genres) {
    }

    /** 활동 부원 전체: 소유자 먼저 → 역할 만든 순 → 닉네임. 페이지 · 서버 찾기 없음 (앱이 거른다) */
    @RequiresClubMember
    @Transactional(readOnly = true)
    public MembershipQueryService.Items<Member> members(UUID clubId, long viewerId, boolean invitable) {
        return new MembershipQueryService.Items<>(query(clubId, viewerId, null, invitable));
    }

    /**
     * 내 동아리 닉네임 · 소개를 통째로. 비우면 전역 값을 쓴다. 바뀐 내 줄을 돌려준다.
     * 사진은 {@code photoId}면 바꾸고 {@code removePhoto}면 빼고, 둘 다 없으면 그대로 (사진 칸을 모르는 옛 앱이 지우지 않게).
     */
    @RequiresClubMember
    @Transactional
    public Member updateMyProfile(UUID clubId, long userId, @Nullable String nickname, @Nullable String bio,
            @Nullable UUID photoId, boolean removePhoto) {
        if (photoId != null && removePhoto) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        Club club = clubs.findByPublicIdAndDeletedAtIsNull(clubId)
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
        ClubMembership mine = memberships.findForUpdateByClubIdAndUserId(club.getId(), userId)
                .filter(m -> m.getStatus() == MembershipStatus.ACTIVE)
                .orElseThrow(() -> new SceneException(ErrorCode.MEMBER_NOT_FOUND));
        mine.changeProfile(nickname, bio);
        Long before = mine.getProfilePhotoId();
        // 응답을 못 받고 다시 보낸 저장이면 이미 붙어 있다
        boolean same = photoId != null && before != null && photos.publicIdOf(before).equals(photoId);
        if (!same && (photoId != null || (removePhoto && before != null))) {
            mine.changeProfilePhoto(photoId == null ? null
                    : photos.use(photoId, userId, PhotoPurpose.MEMBER_PROFILE, club.getId()));
            if (before != null) {
                photos.discard(before, userId);
            }
        }
        em.flush();
        return query(clubId, userId, userId, false).getFirst();
    }

    /** 기수를 바꾸거나 비운다. 본인이거나 부원 · 역할 관리 권한자. 권한자가 남의 것을 바꾸면 그 사람에게 알린다 */
    @RequiresClubMember
    @Transactional
    public void changeCohort(UUID clubId, long actorId, UUID targetId, @Nullable Integer cohort) {
        Club club = clubs.findForShareByPublicIdAndDeletedAtIsNull(clubId)
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
        long targetUserId = users.findByPublicId(targetId).map(User::getId)
                .orElseThrow(() -> new SceneException(ErrorCode.MEMBER_NOT_FOUND));
        boolean mine = targetUserId == actorId;
        // 권한 확인이 내 소속 행도 잡으므로, 서로 고쳐도 교착이 없게 회원 순으로 잡는다
        List<ClubMembership> locked = memberships.findForUpdateByClubIdAndUserIdInOrderByUserIdAsc(club.getId(),
                mine ? List.of(actorId) : List.of(actorId, targetUserId));
        if (!mine) {
            access.recheck(club.getId(), actorId, ClubPermission.MEMBER_MANAGE);
        }
        ClubMembership target = locked.stream()
                .filter(m -> m.getUserId() == targetUserId && m.getStatus() == MembershipStatus.ACTIVE)
                .findFirst()
                .orElseThrow(() -> new SceneException(ErrorCode.MEMBER_NOT_FOUND));
        if (Objects.equals(target.getCohort(), cohort)) {
            return;
        }
        target.changeCohort(cohort);
        if (!mine) {
            notifications.write(List.of(targetUserId), NotificationType.CLUB_COHORT_CHANGED,
                    NotificationTarget.club(club.getId()), targetUserId, actorId, clock.instant());
        }
    }

    /**
     * 동아리 삭제: 소유자만, 소유자 말고 활동 부원이 없을 때만. 대표 사진 지움 표시 · 소유자 칸 비우기 · 이력.
     * 소유자 멤버십은 그대로 둔다(지운 동아리는 읽는 쪽이 거르고, 서비스 관리자 복구 때 그대로 쓴다).
     */
    @RequiresClubMember
    @Transactional
    public void delete(UUID clubId, long actorId) {
        Club club = clubs.findForUpdateByPublicIdAndDeletedAtIsNull(clubId)
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
        if (club.getOwnerUserId() != actorId) {
            throw new SceneException(ErrorCode.FORBIDDEN);
        }
        boolean othersLeft = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM club_memberships
                                       WHERE club_id = :club AND status = 'ACTIVE' AND user_id <> :owner)
                        """)
                .param("club", club.getId())
                .param("owner", actorId)
                .query(Boolean.class)
                .single();
        if (othersLeft) {
            throw new SceneException(ErrorCode.CLUB_HAS_MEMBERS);
        }
        photos.discardClubCover(club.getId());
        club.delete(clock.instant());
        history.save(new MembershipHistory(club.getId(), actorId, MembershipAction.CLUB_DELETED, actorId, null, null,
                null));
        em.flush();
        jdbc.sql(CHECK_OWNER).update();
        jdbc.sql(DEFER_OWNER).update();
        events.publishEvent(new ClubDeleted(club.getId(), actorId, clock.instant()));
    }

    private List<Member> query(UUID clubId, long viewerId, @Nullable Long onlyUserId,
            boolean invitable) {
        boolean manages = jdbc.sql("""
                        SELECT c.owner_user_id = :viewer
                               OR EXISTS (SELECT 1 FROM club_memberships m
                                          JOIN club_role_permissions p ON p.role_id = m.role_id
                                          WHERE m.club_id = c.id AND m.user_id = :viewer AND m.status = 'ACTIVE'
                                            AND p.permission = 'MEMBER_MANAGE')
                        FROM clubs c WHERE c.public_id = :club AND c.deleted_at IS NULL
                        """)
                .param("viewer", viewerId)
                .param("club", clubId)
                .query(Boolean.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
        return jdbc.sql("""
                        SELECT u.public_id, coalesce(m.nickname, u.nickname) AS nickname,
                               coalesce(m.bio, u.bio) AS bio, p.public_id AS photo_public_id,
                               cp.public_id AS club_photo_public_id,
                               r.public_id AS role_public_id, r.name AS role_name, r.staff AS role_staff,
                               r.member_user_id IS NOT NULL AS role_manager,
                               array_to_string(ARRAY(SELECT rp.permission FROM club_role_permissions rp
                                                     WHERE rp.role_id = r.id), ',') AS permissions,
                               c.owner_user_id = m.user_id AS owner, m.joined_at, u.real_name, m.cohort,
                               up.genres[1] AS genre
                        FROM club_memberships m
                        JOIN clubs c ON c.id = m.club_id
                        JOIN users u ON u.id = m.user_id
                        JOIN club_roles r ON r.club_id = m.club_id AND r.id = m.role_id
                        LEFT JOIN user_positions up ON up.user_id = u.id
                        LEFT JOIN photos p ON p.id = u.profile_photo_id
                        LEFT JOIN photos cp ON cp.id = m.profile_photo_id
                        WHERE c.public_id = :club AND c.deleted_at IS NULL AND m.status = 'ACTIVE'
                        """ + (onlyUserId == null ? "" : " AND m.user_id = :only") + (!invitable ? "" : """
                         AND NOT EXISTS (SELECT 1 FROM user_blocks ub
                                         WHERE ub.blocker_user_id = m.user_id AND ub.blocked_user_id = :viewer)""") + """

                        ORDER BY owner DESC, r.id, nickname, m.user_id
                        """)
                .param("club", clubId)
                .param("viewer", viewerId)
                .params(onlyUserId == null ? Map.of() : Map.of("only", onlyUserId))
                .query((rs, n) -> {
                    UUID photo = rs.getObject("photo_public_id", UUID.class);
                    UUID clubPhoto = rs.getObject("club_photo_public_id", UUID.class);
                    Timestamp joined = rs.getTimestamp("joined_at");
                    return new Member(rs.getObject("public_id", UUID.class), rs.getString("nickname"),
                            clubPhoto != null ? photoUrls.internal(clubPhoto, PhotoKeys.Variant.THUMB)
                                    : photo == null ? null : photoUrls.published(photo, PhotoKeys.Variant.THUMB),
                            rs.getString("bio"),
                            MembershipQueryService.RoleRef.of(rs),
                            rs.getBoolean("owner"), joined == null ? null : joined.toInstant(),
                            manages ? rs.getString("real_name") : null,
                            manages && rs.getBoolean("role_manager")
                                    ? ClubRoleService.ordered(ClubRoleService.parse(rs.getString("permissions"))) : null,
                            rs.getObject("cohort", Integer.class), UserPositions.genres(rs.getString("genre")));
                })
                .list();
    }
}
