package scene.club;

import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;
import scene.user.User;
import scene.user.UserRepository;
import scene.user.UserStatus;

/**
 * 가입 신청 · 취소 · 승인 · 거절 (FN-68 · 63) · 나가기 · 강퇴 (FN-2).
 * 멤버십 행을 {@code FOR UPDATE}로 잡고 바꾸며, 이력 · 알림을 같은 트랜잭션에서 쓴다.
 * 활동 멤버십이 끝나는 쓰기는 소유자 외래 키(지연)를 메서드 안에서 검사한다.
 */
@Service
public class MembershipService {

    /** 앱 가입 신청 화면의 개인정보 제공 동의 문구 판. 문구의 뜻이 바뀌면 같이 올린다 */
    static final String CONSENT_VERSION = "2027-01";
    /** 가입 질문을 모르는 옛 앱의 문구 판 (빌드 7까지) */
    static final String OLD_CONSENT_VERSION = "2026-12";

    private static final String CHECK_OWNER = "SET CONSTRAINTS clubs_owner_membership_fkey IMMEDIATE";
    private static final String DEFER_OWNER = "SET CONSTRAINTS clubs_owner_membership_fkey DEFERRED";

    private final ClubRepository clubs;
    private final ClubRoleRepository roles;
    private final ClubMembershipRepository memberships;
    private final MembershipHistoryRepository history;
    private final UserRepository users;
    private final NotificationWriter notifications;
    private final EntityManager em;
    private final JdbcClient jdbc;
    private final ManagerRoles managerRoles;
    private final ClubAccess access;
    private final JoinQuestionService questions;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    MembershipService(ClubRepository clubs, ClubRoleRepository roles, ClubMembershipRepository memberships,
            MembershipHistoryRepository history, UserRepository users, NotificationWriter notifications,
            EntityManager em, JdbcClient jdbc, ManagerRoles managerRoles, ClubAccess access,
            JoinQuestionService questions, Clock clock, ApplicationEventPublisher events) {
        this.clubs = clubs;
        this.roles = roles;
        this.memberships = memberships;
        this.history = history;
        this.users = users;
        this.notifications = notifications;
        this.em = em;
        this.jdbc = jdbc;
        this.managerRoles = managerRoles;
        this.access = access;
        this.questions = questions;
        this.clock = clock;
        this.events = events;
    }

    /**
     * 신청 양식. 입력 규칙은 컨트롤러 요청에서 이미 검사했다.
     *
     * @param answers {질문 번호: 답}. 칸을 모르는 옛 앱이면 없음
     */
    public record Application(@Nullable String realName, @Nullable String nickname, @Nullable String bio,
            @Nullable String reason, @Nullable Map<UUID, String> answers) {
    }

    /** 가입 신청. 승인 필요(또는 강퇴된 적 있음)면 대기, 바로 가입이면 활동 */
    @NoClubPermission("아직 부원이 아닌 사람의 신청")
    @Transactional
    public MembershipStatus apply(UUID clubId, long userId, Application input) {
        Club club = clubForShare(clubId);
        if (!club.isRecruiting()) {
            throw new SceneException(ErrorCode.CLUB_NOT_RECRUITING);
        }
        Instant now = clock.instant();
        Optional<ClubMembership> existing = memberships.findForUpdateByClubIdAndUserId(club.getId(), userId);
        if (existing.filter(m -> m.getStatus() == MembershipStatus.ACTIVE
                || (m.getStatus() == MembershipStatus.PENDING && !isExpired(m, now))).isPresent()) {
            throw new SceneException(ErrorCode.MEMBERSHIP_EXISTS);
        }
        User user = users.findById(userId).orElseThrow();
        if (user.getRealName() == null) {
            if (input.realName() == null) {
                throw new SceneException(ErrorCode.REAL_NAME_REQUIRED);
            }
            user.enterRealName(input.realName(), now);
        }

        ClubMembership membership;
        if (existing.isPresent()) {
            membership = existing.get();
            if (membership.getStatus() == MembershipStatus.PENDING) {
                expire(membership, now);
            }
            membership.reapply(now);
        } else {
            // 동시에 처음 신청하면 club_memberships_club_user_key가 MEMBERSHIP_EXISTS로 막는다
            membership = memberships.save(ClubMembership.applicant(club.getId(), userId, now));
        }
        membership.fillProfile(input.nickname(), input.bio());
        boolean auto = club.getJoinPolicy() == JoinPolicy.AUTO;
        membership.applyWith(input.reason(), auto ? null : questions.check(club.getId(), input.answers()),
                input.answers() == null ? OLD_CONSENT_VERSION : CONSENT_VERSION);

        if (auto && membership.getKickedAt() == null) {
            ClubRole role = role(club, club.getDefaultJoinRoleId());
            membership.activate(role.getId(), now);
            history.save(new MembershipHistory(club.getId(), userId, MembershipAction.AUTO_JOINED, userId, null,
                    role, null));
        } else {
            history.save(new MembershipHistory(club.getId(), userId, MembershipAction.APPLIED, userId, null, null,
                    null));
            notifications.write(managers(club.getId()), NotificationType.CLUB_APPLIED,
                    NotificationTarget.club(club.getId()), userId, userId, now);
        }
        em.flush();
        return membership.getStatus();
    }

    /** 내 대기 신청 취소. 대기 신청이 없으면 아무것도 하지 않는다 (다시 눌러도 같은 결과) */
    @NoClubPermission("본인 신청 취소")
    @Transactional
    public void cancel(UUID clubId, long userId) {
        Club club = club(clubId);
        memberships.findForUpdateByClubIdAndUserId(club.getId(), userId)
                .filter(m -> m.getStatus() == MembershipStatus.PENDING)
                .ifPresent(m -> {
                    m.end(MembershipEndReason.CANCELED, clock.instant());
                    history.save(new MembershipHistory(club.getId(), userId, MembershipAction.CANCELED, userId,
                            null, null, null));
                });
    }

    @RequiresClubPermission(ClubPermission.MEMBER_MANAGE)
    @Transactional
    public void approve(UUID clubId, long actorId, UUID applicantId) {
        Club club = clubForShare(clubId);
        access.recheck(club.getId(), actorId, ClubPermission.MEMBER_MANAGE);
        ClubMembership membership = pendingApplication(club, applicantId);
        Instant appliedAt = membership.getAppliedAt();
        ClubRole role = role(club, club.getDefaultJoinRoleId());
        membership.activate(role.getId(), clock.instant());
        history.save(new MembershipHistory(club.getId(), membership.getUserId(), MembershipAction.APPROVED, actorId,
                null, role, null));
        notifications.write(List.of(membership.getUserId()), NotificationType.CLUB_APPROVED,
                NotificationTarget.club(club.getId()), membership.getUserId(), actorId, appliedAt);
        checkOwner();
    }

    @RequiresClubPermission(ClubPermission.MEMBER_MANAGE)
    @Transactional
    public void reject(UUID clubId, long actorId, UUID applicantId, @Nullable String reason, boolean shareReason) {
        Club club = clubForShare(clubId);
        access.recheck(club.getId(), actorId, ClubPermission.MEMBER_MANAGE);
        ClubMembership membership = pendingApplication(club, applicantId);
        membership.end(MembershipEndReason.REJECTED, clock.instant());
        history.save(MembershipHistory.rejected(club.getId(), membership.getUserId(), actorId, reason, shareReason));
        notifications.write(List.of(membership.getUserId()), NotificationType.CLUB_REJECTED,
                NotificationTarget.club(club.getId()), membership.getUserId(), actorId, membership.getAppliedAt());
    }

    /** 나가기. 소유자는 양도가 먼저 */
    @RequiresClubMember
    @Transactional
    public void leave(UUID clubId, long userId) {
        Club club = clubForShare(clubId);
        if (club.getOwnerUserId() == userId) {
            throw new SceneException(ErrorCode.OWNER_PROTECTED);
        }
        ClubMembership membership = memberships.findForUpdateByClubIdAndUserId(club.getId(), userId)
                .filter(m -> m.getStatus() == MembershipStatus.ACTIVE)
                .orElseThrow(() -> new SceneException(ErrorCode.MEMBER_NOT_FOUND));
        endActive(club, membership, MembershipEndReason.LEFT, MembershipAction.LEFT, userId);
    }

    /** 강퇴. 소유자 · 본인은 안 되고, 대상 역할의 권한이 모두 내게 있어야 한다 (소유자는 예외) */
    @RequiresClubPermission(ClubPermission.MEMBER_MANAGE)
    @Transactional
    public void kick(UUID clubId, long actorId, UUID targetId) {
        Club club = clubForShare(clubId);
        Long targetUserId = users.findByPublicId(targetId).map(User::getId)
                .orElseThrow(() -> new SceneException(ErrorCode.MEMBER_NOT_FOUND));
        if (targetUserId == actorId) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        if (club.getOwnerUserId().equals(targetUserId)) {
            throw new SceneException(ErrorCode.OWNER_PROTECTED);
        }
        // 서로 내보내도 교착이 없게 두 사람의 소속을 회원 순으로 잡는다
        List<ClubMembership> locked = memberships.findForUpdateByClubIdAndUserIdInOrderByUserIdAsc(club.getId(),
                List.of(actorId, targetUserId));
        access.recheck(club.getId(), actorId, ClubPermission.MEMBER_MANAGE);
        ClubMembership target = locked.stream()
                .filter(m -> m.getUserId().equals(targetUserId) && m.getStatus() == MembershipStatus.ACTIVE)
                .findFirst()
                .orElseThrow(() -> new SceneException(ErrorCode.MEMBER_NOT_FOUND));
        if (club.getOwnerUserId() != actorId && !coversRole(club.getId(), actorId, target.getRoleId())) {
            throw new SceneException(ErrorCode.FORBIDDEN);
        }
        endActive(club, target, MembershipEndReason.KICKED, MembershipAction.KICKED, actorId);
    }

    /** 30일 지난 신청을 만료로 (이력, 알림 없음). 만료 일괄 처리도 이 기록을 쓴다. 부르는 쪽 트랜잭션 안에서 */
    public void expire(ClubMembership membership, Instant now) {
        membership.end(MembershipEndReason.EXPIRED, now);
        history.save(new MembershipHistory(membership.getClubId(), membership.getUserId(), MembershipAction.EXPIRED,
                null, null, null, null));
    }

    /** 미리보기의 내 가입 상태와 같은 기준 (신청 시각이 없는 대기는 만료로 보지 않음) */
    static boolean isExpired(ClubMembership pending, Instant now) {
        return pending.getAppliedAt() != null
                && !pending.getAppliedAt().isAfter(now.minus(ClubQueryService.APPLICATION_TTL));
    }

    private void endActive(Club club, ClubMembership membership, MembershipEndReason reason, MembershipAction action,
            long actorId) {
        ClubRole from = role(club, membership.getRoleId());
        membership.end(reason, clock.instant());
        history.save(new MembershipHistory(club.getId(), membership.getUserId(), action, actorId, from, null, null));
        checkOwner();
        managerRoles.remove(club.getId(), membership.getUserId());
        events.publishEvent(new MembershipEnded(club.getId(), membership.getUserId(), actorId, clock.instant()));
    }

    /** 처리할 대기 신청: 대기 · 30일 안 · 신청자가 활동 회원 */
    private ClubMembership pendingApplication(Club club, UUID applicantId) {
        User applicant = users.findByPublicId(applicantId)
                .filter(u -> u.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(() -> new SceneException(ErrorCode.APPLICATION_NOT_FOUND));
        return memberships.findForUpdateByClubIdAndUserId(club.getId(), applicant.getId())
                .filter(m -> m.getStatus() == MembershipStatus.PENDING && !isExpired(m, clock.instant()))
                .orElseThrow(() -> new SceneException(ErrorCode.APPLICATION_NOT_FOUND));
    }

    /** 내 역할이 대상 역할의 권한을 모두 가졌나 */
    private boolean coversRole(long clubId, long actorId, Long targetRoleId) {
        return jdbc.sql("""
                        SELECT NOT EXISTS (
                            SELECT permission FROM club_role_permissions WHERE role_id = :target
                            EXCEPT
                            SELECT p.permission FROM club_role_permissions p
                            JOIN club_memberships m ON m.role_id = p.role_id
                            WHERE m.club_id = :club AND m.user_id = :actor AND m.status = 'ACTIVE')
                        """)
                .param("target", targetRoleId)
                .param("club", clubId)
                .param("actor", actorId)
                .query(Boolean.class)
                .single();
    }

    /** 가입 신청 알림을 받는 사람: 활동 회원인 소유자 · 부원 · 역할 관리 권한자 */
    private List<Long> managers(long clubId) {
        return jdbc.sql("""
                        SELECT m.user_id FROM club_memberships m
                        JOIN users u ON u.id = m.user_id AND u.status = 'ACTIVE'
                        JOIN clubs c ON c.id = m.club_id
                        WHERE m.club_id = :club AND m.status = 'ACTIVE'
                          AND (c.owner_user_id = m.user_id
                               OR EXISTS (SELECT 1 FROM club_role_permissions p
                                          WHERE p.role_id = m.role_id AND p.permission = 'MEMBER_MANAGE'))
                        ORDER BY m.user_id
                        """)
                .param("club", clubId)
                .query(Long.class)
                .list();
    }

    private Club club(UUID clubId) {
        return clubs.findByPublicIdAndDeletedAtIsNull(clubId)
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
    }

    /** 가입 기본 역할 · 소유자 값을 읽는 쓰기의 첫 읽기 (동아리 행 {@code FOR SHARE}, roles.md 잠금) */
    private Club clubForShare(UUID clubId) {
        return clubs.findForShareByPublicIdAndDeletedAtIsNull(clubId)
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
    }

    private ClubRole role(Club club, Long roleId) {
        return roles.findByClubIdAndId(club.getId(), roleId).orElseThrow();
    }

    /** 소유자 외래 키(지연)를 여기서 검사하고 되돌린다 (db.md 동아리 만들기 5단계와 같은 이유) */
    private void checkOwner() {
        em.flush();
        jdbc.sql(CHECK_OWNER).update();
        jdbc.sql(DEFER_OWNER).update();
    }
}
