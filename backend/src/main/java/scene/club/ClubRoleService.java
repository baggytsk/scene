package scene.club;

import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.user.UserStatus;

/**
 * 역할 만들기 · 바꾸기 · 지우기 · 가입 설정 · 여러 명 역할 지정 · 매니저 정하기 · 소유자 넘기기 (FN-2 · 42).
 *
 * <p>권한 비교 (소유자는 모두 예외): A 넣는 권한 ⊆ 내 권한 · B 손대는 역할의 권한 ⊆ 내 권한 ·
 * C 내 역할은 내가 못 바꾼다 · D 소유자 멤버십의 역할은 손대지 않는다 ·
 * E 가입 기본 역할에는 부원 · 역할 관리와 동아리 정보 · 행사 권한이 없다 (소유자도) ·
 * F 함께 쓰는 역할에는 운영 권한을 새로 넣지 못한다. 이미 든 것은 두거나 뺄 수만 있고, 운영진 역할만 예외다 (소유자도).
 *
 * <p>매니저는 한 사람만 쓰는 역할 한 줄이다. 역할 번호로는 다룰 수 없고({@link #role}이 404), 끝나는 길은 모두
 * {@link ManagerRoles}가 지운다.
 *
 * <p>잠금: 모든 쓰기는 동아리 행 {@code FOR UPDATE}를 첫 읽기로, 그다음 멤버십을 user_id 순으로.
 */
@Service
public class ClubRoleService {

    /** 가입 기본 역할에 둘 수 없는 권한 (규칙 E) */
    static final Set<ClubPermission> NOT_FOR_JOIN_ROLE = EnumSet.of(ClubPermission.MEMBER_MANAGE,
            ClubPermission.CLUB_MANAGE);

    /** 나누기 전의 권한 → 나뉜 짝. 짝을 모르는 옛 앱은 부모 스위치 하나로 둘을 켜고 끈다 */
    private static final Map<ClubPermission, ClubPermission> SPLIT = Map.of(
            ClubPermission.RESOURCE_MANAGE, ClubPermission.ITEM_MANAGE,
            ClubPermission.NOTICE_MANAGE, ClubPermission.POST_MANAGE);

    /** 매니저 이름으로 쓸 수 없는 말. 진짜 소유자 · 운영진으로 보이지 않게 (띄어쓰기 무시) */
    private static final Set<String> RESERVED_NAMES = Set.of("소유자", "회장", "운영진");

    private static final String CHECK_JOIN_ROLE = "SET CONSTRAINTS clubs_default_join_role_fkey IMMEDIATE";
    private static final String DEFER_JOIN_ROLE = "SET CONSTRAINTS clubs_default_join_role_fkey DEFERRED";
    private static final String CHECK_OWNER = "SET CONSTRAINTS clubs_owner_membership_fkey IMMEDIATE";
    private static final String DEFER_OWNER = "SET CONSTRAINTS clubs_owner_membership_fkey DEFERRED";

    private final ClubRepository clubs;
    private final ClubRoleRepository roles;
    private final ClubMembershipRepository memberships;
    private final MembershipHistoryRepository history;
    private final EntityManager em;
    private final JdbcClient jdbc;
    private final ManagerRoles managers;
    private final ClubAccess access;
    private final Clock clock;

    ClubRoleService(ClubRepository clubs, ClubRoleRepository roles, ClubMembershipRepository memberships,
            MembershipHistoryRepository history, EntityManager em, JdbcClient jdbc, ManagerRoles managers,
            ClubAccess access, Clock clock) {
        this.clubs = clubs;
        this.roles = roles;
        this.memberships = memberships;
        this.history = history;
        this.em = em;
        this.jdbc = jdbc;
        this.managers = managers;
        this.access = access;
        this.clock = clock;
    }

    /** 역할 한 줄. 권한은 정해진 순서(enum 순). {@code staff}는 동아리마다 하나인 운영진 역할 */
    public record RoleItem(UUID roleId, String name, List<ClubPermission> permissions, int memberCount,
            boolean defaultJoin, boolean staff) {
    }

    public record JoinSettings(JoinPolicy joinPolicy, UUID defaultJoinRoleId) {
    }

    /** 함께 쓰는 역할 목록: 만든 순. 부원 수는 그 역할의 활동 부원(소유자 포함) */
    @RequiresClubMember
    @Transactional(readOnly = true)
    public MembershipQueryService.Items<RoleItem> roles(UUID clubId) {
        List<RoleItem> items = jdbc.sql("""
                        SELECT r.public_id, r.name, r.staff, r.id = c.default_join_role_id AS default_join,
                               (SELECT count(*) FROM club_memberships m
                                WHERE m.club_id = r.club_id AND m.role_id = r.id AND m.status = 'ACTIVE') AS members,
                               array_to_string(ARRAY(SELECT p.permission FROM club_role_permissions p
                                                     WHERE p.role_id = r.id), ',') AS permissions
                        FROM club_roles r
                        JOIN clubs c ON c.id = r.club_id
                        WHERE c.public_id = :club AND c.deleted_at IS NULL AND r.member_user_id IS NULL
                        ORDER BY r.id
                        """)
                .param("club", clubId)
                .query((rs, n) -> new RoleItem(rs.getObject("public_id", UUID.class), rs.getString("name"),
                        ordered(parse(rs.getString("permissions"))), rs.getInt("members"),
                        rs.getBoolean("default_join"), rs.getBoolean("staff")))
                .list();
        return new MembershipQueryService.Items<>(items);
    }

    @RequiresClubPermission(ClubPermission.MEMBER_MANAGE)
    @Transactional
    public RoleItem create(UUID clubId, long actorId, String name, Set<ClubPermission> granted) {
        Club club = lockedClub(clubId);
        Actor actor = actor(club, actorId);
        actor.require(granted);
        requireNoNewOperation(Set.of(), granted);
        // 같은 이름은 club_roles_club_name_key가 ROLE_NAME_TAKEN으로 막는다 (IDENTITY라 바로 INSERT)
        ClubRole role = roles.save(new ClubRole(club.getId(), name));
        changePermissions(role, Set.of(), granted);
        writeRoleHistory(club, role, "CREATED", actorId, null, null, role.getName(), granted);
        em.flush();
        return new RoleItem(role.getPublicId(), role.getName(), ordered(granted), 0, false, false);
    }

    /**
     * 이름 · 권한을 통째로 바꾼다.
     *
     * @param splitAware 나뉜 권한을 아는 앱인가. 모르는 옛 앱이면 짝 권한을 부모에 맞춘 뒤 검사한다
     */
    @RequiresClubPermission(ClubPermission.MEMBER_MANAGE)
    @Transactional
    public RoleItem update(UUID clubId, long actorId, UUID roleId, String name, Set<ClubPermission> requested,
            boolean splitAware) {
        Club club = lockedClub(clubId);
        ClubRole role = role(club, roleId);
        Set<ClubPermission> current = permissionsOf(role.getId());
        Set<ClubPermission> wanted = splitAware ? requested : withSplit(current, requested);
        Actor actor = actor(club, actorId);
        actor.requireNotOwnRole(role.getId());
        actor.require(current);
        actor.require(wanted);
        boolean defaultJoin = role.getId().equals(club.getDefaultJoinRoleId());
        if (defaultJoin) {
            requireJoinable(wanted);
        }
        if (!role.isStaff()) {
            requireNoNewOperation(current, wanted);
        }

        String nameBefore = role.getName();
        boolean changed = !nameBefore.equals(name) || !current.equals(wanted);
        if (changed) {
            role.rename(name);
            changePermissions(role, current, wanted);
            writeRoleHistory(club, role, "UPDATED", actorId, nameBefore, current, name, wanted);
        }
        // 이름 바꾸기 UPDATE를 여기서 보내야 같은 이름 위반이 ROLE_NAME_TAKEN으로 바뀐다
        em.flush();
        return new RoleItem(role.getPublicId(), role.getName(), ordered(wanted), memberCount(club, role),
                defaultJoin, role.isStaff());
    }

    /** 지우기: 그 역할의 활동 부원(소유자 포함)은 가입 기본 역할로 옮기고 이력을 남긴다 */
    @RequiresClubPermission(ClubPermission.MEMBER_MANAGE)
    @Transactional
    public void delete(UUID clubId, long actorId, UUID roleId) {
        Club club = lockedClub(clubId);
        ClubRole role = role(club, roleId);
        if (role.getId().equals(club.getDefaultJoinRoleId())) {
            throw new SceneException(ErrorCode.ROLE_IS_DEFAULT_JOIN);
        }
        ClubRole joinRole = roles.findByClubIdAndId(club.getId(), club.getDefaultJoinRoleId()).orElseThrow();
        Set<ClubPermission> current = permissionsOf(role.getId());
        Actor actor = actor(club, actorId);
        actor.requireNotOwnRole(role.getId());
        actor.require(current);
        if (role.isStaff()) {
            throw new SceneException(ErrorCode.STAFF_ROLE_REQUIRED);
        }
        // 옮겨 갈 가입 기본 역할도 내 권한 안이어야 한다 (지우는 사람에게도 없는 권한이 퍼지지 않게)
        actor.require(permissionsOf(joinRole.getId()));

        List<ClubMembership> moved = memberships.findForUpdateByClubIdAndRoleIdOrderByUserIdAsc(club.getId(),
                role.getId());
        List<MembershipHistory> records = new ArrayList<>();
        for (ClubMembership m : moved) {
            m.changeRole(joinRole.getId());
            records.add(new MembershipHistory(club.getId(), m.getUserId(), MembershipAction.ROLE_CHANGED, actorId,
                    role, joinRole, null));
        }
        history.saveAll(records);
        writeRoleHistory(club, role, "DELETED", actorId, role.getName(), current, null, null);
        em.flush();
        // 권한 행은 ON DELETE CASCADE, 이력의 역할 ID는 ON DELETE SET NULL (이름 복사본은 남는다)
        roles.delete(role);
        em.flush();
        jdbc.sql(CHECK_JOIN_ROLE).update();
        jdbc.sql(DEFER_JOIN_ROLE).update();
    }

    @RequiresClubPermission(ClubPermission.MEMBER_MANAGE)
    @Transactional
    public JoinSettings changeJoinSettings(UUID clubId, long actorId, JoinPolicy policy, UUID defaultJoinRoleId) {
        Club club = lockedClub(clubId);
        ClubRole role = role(club, defaultJoinRoleId);
        Set<ClubPermission> rolePermissions = permissionsOf(role.getId());
        actor(club, actorId).require(rolePermissions);
        // 막지 않으면 권한을 뺀 운영진을 기본 역할로 둔 뒤 다시 넣어, 새로 가입한 모두에게 운영 권한이 간다
        if (role.isStaff()) {
            throw new SceneException(ErrorCode.STAFF_ROLE_NOT_FOR_JOIN);
        }
        requireJoinable(rolePermissions);
        club.changeJoinPolicy(policy);
        club.changeDefaultJoinRole(role.getId());
        em.flush();
        jdbc.sql(CHECK_JOIN_ROLE).update();
        jdbc.sql(DEFER_JOIN_ROLE).update();
        return new JoinSettings(policy, role.getPublicId());
    }

    /**
     * 여러 명(1~100) 역할 지정. 하나라도 안 되면 아무도 바뀌지 않는다. 이미 그 역할인 사람은 건너뛴다.
     * 돌려주는 값은 실제로 바뀐 수.
     */
    @RequiresClubPermission(ClubPermission.MEMBER_MANAGE)
    @Transactional
    public int assignRole(UUID clubId, long actorId, Set<UUID> userIds, UUID roleId) {
        Club club = lockedClub(clubId);
        ClubRole role = role(club, roleId);
        Actor actor = actor(club, actorId);
        actor.require(permissionsOf(role.getId()));

        Map<UUID, Long> ids = activeUserIds(userIds);
        if (ids.containsValue(actorId)) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        if (ids.size() != userIds.size()) {
            throw new SceneException(ErrorCode.MEMBER_NOT_FOUND);
        }
        List<ClubMembership> targets = memberships.findForUpdateByClubIdAndUserIdInOrderByUserIdAsc(club.getId(),
                ids.values()).stream().filter(m -> m.getStatus() == MembershipStatus.ACTIVE).toList();
        if (targets.size() != ids.size()) {
            throw new SceneException(ErrorCode.MEMBER_NOT_FOUND);
        }
        if (ids.containsValue(club.getOwnerUserId())) {
            throw new SceneException(ErrorCode.OWNER_PROTECTED);
        }
        Map<Long, ClubRole> fromRoles = new HashMap<>();
        for (ClubMembership m : targets) {
            ClubRole from = fromRoles.computeIfAbsent(m.getRoleId(),
                    id -> roles.findByClubIdAndId(club.getId(), id).orElseThrow());
            actor.require(permissionsOf(from.getId()));
        }

        List<MembershipHistory> records = new ArrayList<>();
        for (ClubMembership m : targets) {
            if (m.getRoleId().equals(role.getId())) {
                continue;
            }
            records.add(new MembershipHistory(club.getId(), m.getUserId(), MembershipAction.ROLE_CHANGED, actorId,
                    fromRoles.get(m.getRoleId()), role, null));
            m.changeRole(role.getId());
        }
        history.saveAll(records);
        em.flush();
        for (ClubMembership m : targets) {
            managers.remove(club.getId(), m.getUserId());
        }
        return records.size();
    }

    /**
     * 한 사람을 매니저로: 이름과 권한을 그 사람에게만 정한다. 이미 매니저면 고친다.
     * 운영 권한이 하나도 없으면 매니저가 아니라 부원이므로 거절한다 (앱이 가입 기본 역할을 지정한다).
     *
     * @param splitAware 나뉜 권한을 아는 앱인가. 모르는 앱이 매니저를 고치면 역할과 같이 짝 권한을 부모에 맞춘다
     */
    @RequiresClubPermission(ClubPermission.MEMBER_MANAGE)
    @Transactional
    public void setManager(UUID clubId, long actorId, UUID userId, String name, Set<ClubPermission> requested,
            boolean splitAware) {
        if (requested.stream().noneMatch(ClubPermission.OPERATION::contains)
                || RESERVED_NAMES.contains(name.replaceAll("[\\s\\p{Z}\\p{Cf}]", ""))) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        Club club = lockedClub(clubId);
        Actor actor = actor(club, actorId);
        actor.require(requested);
        Long targetId = activeUserIds(Set.of(userId)).get(userId);
        if (targetId == null) {
            throw new SceneException(ErrorCode.MEMBER_NOT_FOUND);
        }
        if (targetId == actorId) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        // 탈퇴 완료는 동아리 행을 잡지 않으므로 소속 행도 잡고 상태를 본다
        ClubMembership target = memberships.findForUpdateByClubIdAndUserId(club.getId(), targetId)
                .filter(m -> m.getStatus() == MembershipStatus.ACTIVE)
                .orElseThrow(() -> new SceneException(ErrorCode.MEMBER_NOT_FOUND));
        if (club.getOwnerUserId().equals(targetId)) {
            throw new SceneException(ErrorCode.OWNER_PROTECTED);
        }
        ClubRole from = roles.findByClubIdAndId(club.getId(), target.getRoleId()).orElseThrow();
        Set<ClubPermission> current = permissionsOf(from.getId());
        actor.require(current);
        Set<ClubPermission> granted = splitAware || !from.isManager() ? requested : withSplit(current, requested);
        actor.require(granted);
        if (granted.stream().noneMatch(ClubPermission.OPERATION::contains)) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }

        if (from.isManager()) {
            String nameBefore = from.getName();
            if (!nameBefore.equals(name) || !current.equals(granted)) {
                from.rename(name);
                changePermissions(from, current, granted);
                writeRoleHistory(club, from, "UPDATED", actorId, nameBefore, current, name, granted);
            }
        } else {
            ClubRole role = roles.save(ClubRole.manager(club.getId(), targetId, name));
            changePermissions(role, Set.of(), granted);
            writeRoleHistory(club, role, "CREATED", actorId, null, null, name, granted);
            target.changeRole(role.getId());
            history.save(new MembershipHistory(club.getId(), targetId, MembershipAction.ROLE_CHANGED, actorId, from,
                    role, null));
        }
        em.flush();
    }

    /**
     * 소유자 넘기기. 받는 사람은 활동 회원 · 활동 부원. 넘긴 뒤 내 역할을 고를 수 있고, 비우면 지금 역할 그대로.
     * 소유자 확인은 동아리 행을 잠근 뒤 한다 (넘기기 · 삭제 · 다른 넘기기가 차례로 간다).
     */
    @RequiresClubMember
    @Transactional
    public void transferOwner(UUID clubId, long actorId, UUID newOwnerId, @Nullable UUID previousOwnerRoleId) {
        Club club = lockedClub(clubId);
        if (club.getOwnerUserId() != actorId) {
            throw new SceneException(ErrorCode.FORBIDDEN);
        }
        ClubRole nextRole = previousOwnerRoleId == null ? null : role(club, previousOwnerRoleId);
        Long targetId = activeUserIds(Set.of(newOwnerId)).get(newOwnerId);
        if (targetId != null && targetId == actorId) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        if (targetId == null) {
            throw new SceneException(ErrorCode.MEMBER_NOT_FOUND);
        }
        Map<Long, ClubMembership> locked = memberships.findForUpdateByClubIdAndUserIdInOrderByUserIdAsc(
                        club.getId(), List.of(actorId, targetId)).stream()
                .collect(Collectors.toMap(ClubMembership::getUserId, m -> m));
        ClubMembership target = locked.get(targetId);
        // 소속을 잡은 뒤 회원 상태를 다시 본다: 그 사이 탈퇴를 신청한 사람에게 넘기면 회장 없는 동아리가 된다
        if (target == null || target.getStatus() != MembershipStatus.ACTIVE
                || !activeUserIds(Set.of(newOwnerId)).containsKey(newOwnerId)) {
            throw new SceneException(ErrorCode.MEMBER_NOT_FOUND);
        }

        club.transferOwner(targetId);
        List<MembershipHistory> records = new ArrayList<>();
        records.add(new MembershipHistory(club.getId(), targetId, MembershipAction.OWNER_TRANSFERRED, actorId,
                null, null, null));
        ClubMembership mine = locked.get(actorId);
        if (nextRole != null && !nextRole.getId().equals(mine.getRoleId())) {
            ClubRole from = roles.findByClubIdAndId(club.getId(), mine.getRoleId()).orElseThrow();
            mine.changeRole(nextRole.getId());
            records.add(new MembershipHistory(club.getId(), actorId, MembershipAction.ROLE_CHANGED, actorId, from,
                    nextRole, null));
        }
        history.saveAll(records);
        em.flush();
        managers.becameOwner(club.getId(), targetId, actorId, clock.instant());
        jdbc.sql(CHECK_OWNER).update();
        jdbc.sql(DEFER_OWNER).update();
    }

    // ── 도우미 ──

    /** 요청한 사람의 자리: 소유자면 모두 통과, 아니면 역할의 권한 */
    private final class Actor {

        private final boolean owner;
        private final @Nullable Long roleId;
        private final Set<ClubPermission> granted;

        private Actor(boolean owner, @Nullable Long roleId, Set<ClubPermission> granted) {
            this.owner = owner;
            this.roleId = roleId;
            this.granted = granted;
        }

        /** 규칙 A · B: 이 권한이 모두 내게 있다 */
        void require(Collection<ClubPermission> needed) {
            if (!owner && !granted.containsAll(needed)) {
                throw new SceneException(ErrorCode.FORBIDDEN);
            }
        }

        /** 규칙 C: 내 역할은 소유자만 고친다 */
        void requireNotOwnRole(Long targetRoleId) {
            if (!owner && targetRoleId.equals(roleId)) {
                throw new SceneException(ErrorCode.FORBIDDEN);
            }
        }
    }

    /** 동아리 행을 잡은 뒤에 부른다. '부원 · 역할 관리'가 아직 있는지부터 본다 */
    private Actor actor(Club club, long actorId) {
        access.recheck(club.getId(), actorId, ClubPermission.MEMBER_MANAGE);
        if (club.getOwnerUserId() == actorId) {
            return new Actor(true, null, EnumSet.allOf(ClubPermission.class));
        }
        Long roleId = memberships.findByClubIdAndUserId(club.getId(), actorId)
                .filter(m -> m.getStatus() == MembershipStatus.ACTIVE)
                .map(ClubMembership::getRoleId)
                .orElseThrow(() -> new SceneException(ErrorCode.FORBIDDEN));
        return new Actor(false, roleId, permissionsOf(roleId));
    }

    /** 규칙 E */
    private static void requireJoinable(Set<ClubPermission> rolePermissions) {
        if (rolePermissions.stream().anyMatch(NOT_FOR_JOIN_ROLE::contains)) {
            throw new SceneException(ErrorCode.JOIN_ROLE_TOO_BROAD);
        }
    }

    /** 규칙 F */
    private static void requireNoNewOperation(Set<ClubPermission> current, Set<ClubPermission> wanted) {
        if (wanted.stream().anyMatch(p -> ClubPermission.OPERATION.contains(p) && !current.contains(p))) {
            throw new SceneException(ErrorCode.OPERATION_PERMISSION_NOT_ALLOWED);
        }
    }

    /** 옛 앱의 요청: 부모를 켜거나 끄면 짝도 함께, 부모가 그대로면 짝은 지금 값 그대로 */
    private static Set<ClubPermission> withSplit(Set<ClubPermission> current, Set<ClubPermission> requested) {
        Set<ClubPermission> result = EnumSet.noneOf(ClubPermission.class);
        result.addAll(requested);
        SPLIT.forEach((parent, half) -> {
            boolean on = requested.contains(parent);
            if (on == current.contains(parent) ? current.contains(half) : on) {
                result.add(half);
            } else {
                result.remove(half);
            }
        });
        return result;
    }

    /** 이 서버가 모르는 권한(더 새 서버가 넣은 것)은 빼고 읽는다 */
    private Set<ClubPermission> permissionsOf(Long roleId) {
        Set<ClubPermission> result = EnumSet.noneOf(ClubPermission.class);
        jdbc.sql("SELECT permission FROM club_role_permissions WHERE role_id = :role")
                .param("role", roleId)
                .query(String.class)
                .list()
                .forEach(p -> result.addAll(parse(p)));
        return result;
    }

    /** 차이만 반영한다. 이 서버가 모르는 권한 행은 건드리지 않는다 */
    private void changePermissions(ClubRole role, Set<ClubPermission> current, Set<ClubPermission> wanted) {
        for (ClubPermission p : ClubPermission.values()) {
            if (current.contains(p) == wanted.contains(p)) {
                continue;
            }
            jdbc.sql(wanted.contains(p)
                            ? "INSERT INTO club_role_permissions (role_id, permission) VALUES (:role, :permission)"
                            : "DELETE FROM club_role_permissions WHERE role_id = :role AND permission = :permission")
                    .param("role", role.getId())
                    .param("permission", p.name())
                    .update();
        }
    }

    /** 공개 ID → 내부 ID. 활동 회원만 (정지 · 탈퇴 대기는 빠져 404가 된다) */
    private Map<UUID, Long> activeUserIds(Set<UUID> publicIds) {
        Map<UUID, Long> result = new HashMap<>();
        jdbc.sql("SELECT id, public_id FROM users WHERE public_id IN (:ids) AND status = :status")
                .param("ids", publicIds)
                .param("status", UserStatus.ACTIVE.name())
                .query(rs -> {
                    result.put(rs.getObject("public_id", UUID.class), rs.getLong("id"));
                });
        return result;
    }

    private int memberCount(Club club, ClubRole role) {
        return jdbc.sql("""
                        SELECT count(*) FROM club_memberships
                        WHERE club_id = :club AND role_id = :role AND status = 'ACTIVE'
                        """)
                .param("club", club.getId())
                .param("role", role.getId())
                .query(Integer.class)
                .single();
    }

    private void writeRoleHistory(Club club, ClubRole role, String action, long actorId,
            @Nullable String nameBefore, @Nullable Set<ClubPermission> before, @Nullable String nameAfter,
            @Nullable Set<ClubPermission> after) {
        jdbc.sql("""
                        INSERT INTO club_role_history (club_id, role_public_id, action, actor_user_id,
                                                       name_before, name_after, permissions_before, permissions_after,
                                                       member_user_id)
                        VALUES (:club, :role, :action, :actor, :nameBefore, :nameAfter,
                                CAST(string_to_array(:before, ',') AS varchar(30)[]),
                                CAST(string_to_array(:after, ',') AS varchar(30)[]),
                                CAST(:member AS bigint))
                        """)
                .param("club", club.getId())
                .param("role", role.getPublicId())
                .param("member", role.getMemberUserId())
                .param("action", action)
                .param("actor", actorId)
                .param("nameBefore", nameBefore)
                .param("nameAfter", nameAfter)
                .param("before", join(before))
                .param("after", join(after))
                .update();
    }

    private Club lockedClub(UUID clubId) {
        return clubs.findForUpdateByPublicIdAndDeletedAtIsNull(clubId)
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
    }

    /** 함께 쓰는 역할. 매니저 역할의 번호는 없는 역할로 본다 */
    private ClubRole role(Club club, UUID roleId) {
        return roles.findByClubIdAndPublicIdAndMemberUserIdIsNull(club.getId(), roleId)
                .orElseThrow(() -> new SceneException(ErrorCode.ROLE_NOT_FOUND));
    }

    static List<ClubPermission> ordered(Collection<ClubPermission> permissions) {
        return permissions.isEmpty() ? List.of() : List.copyOf(EnumSet.copyOf(permissions));
    }

    /** 쉼표로 이은 권한. 이 서버가 모르는 값은 건너뛴다 (되돌린 서버에서 동아리 화면이 멈추지 않게) */
    static Set<ClubPermission> parse(@Nullable String joined) {
        Set<ClubPermission> result = EnumSet.noneOf(ClubPermission.class);
        if (joined != null) {
            List<String> names = Arrays.asList(joined.split(","));
            Arrays.stream(ClubPermission.values()).filter(p -> names.contains(p.name())).forEach(result::add);
        }
        return result;
    }

    private static @Nullable String join(@Nullable Set<ClubPermission> permissions) {
        return permissions == null ? null
                : ordered(permissions).stream().map(Enum::name).collect(Collectors.joining(","));
    }
}
