package scene.club;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.web.IdCursor;

/**
 * 운영진이 보는 기록 두 가지 (FN-2: 누가 · 언제 · 무엇): 가입 · 역할 지정 기록(멤버십 이력)과 역할 변경 기록.
 * 최근순, 커서는 마지막 항목의 내부 번호. 닉네임은 동아리 닉네임 → 전역 닉네임, 실명은 싣지 않는다.
 */
@Service
public class ClubHistoryQueryService {

    private final JdbcClient jdbc;
    private final Clock clock;

    ClubHistoryQueryService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record HistoryPage<T>(List<T> items, @Nullable String nextCursor) {
    }

    /** 기록에 나오는 사람. 탈퇴 완료로 익명화된 회원은 닉네임이 비어 있을 수 있다 */
    public record Person(UUID userId, @Nullable String nickname) {
    }

    /** 그때의 역할. 이름은 기록 시점의 복사본, 역할이 지워졌으면 roleId는 비어 있다 */
    public record RoleName(@Nullable UUID roleId, String name) {
    }

    public record MemberRecord(MembershipAction action, Person user, @Nullable Person actor,
            @Nullable RoleName fromRole, @Nullable RoleName toRole, @Nullable String reason,
            Instant createdAt) {
    }

    public record RoleState(String name, List<ClubPermission> permissions) {
    }

    /** @param member 한 사람만 쓰던 역할의 지난 기록이면 그 사람. 그 밖이거나 그 회원이 탈퇴했으면 없음 */
    public record RoleRecord(String action, UUID roleId, @Nullable RoleState before, @Nullable RoleState after,
            Person actor, @Nullable Person member, Instant createdAt) {
    }

    /** 지난 부원. 실명 · 내보냈는지 · 이유는 싣지 않는다. {@code joinedAt}~{@code endedAt}은 마지막 활동 기간.
     * 다시 신청해 대기 중이면 신청 목록에만 나온다 */
    public record PastMember(UUID userId, String nickname, @Nullable String roleName, @Nullable Instant joinedAt,
            Instant endedAt) {
    }

    @RequiresClubPermission(ClubPermission.MEMBER_MANAGE)
    @Transactional(readOnly = true)
    public HistoryPage<PastMember> pastMembers(UUID clubId, @Nullable String cursor, int size) {
        long club = clubId(clubId);
        Long before = cursor == null ? null : IdCursor.decode(cursor);
        List<Long> ids = new ArrayList<>();
        List<PastMember> items = jdbc.sql("""
                        SELECT h.id, u.public_id, coalesce(m.nickname, u.nickname) AS nickname, h.from_role_name,
                               m.joined_at, h.created_at
                        FROM membership_history h
                        JOIN club_memberships m ON m.club_id = h.club_id AND m.user_id = h.user_id
                                               AND m.status <> 'ACTIVE'
                                               AND NOT (m.status = 'PENDING' AND m.applied_at > :cutoff)
                        JOIN users u ON u.id = h.user_id AND u.status <> 'WITHDRAWN'
                        WHERE h.club_id = :club AND h.action IN ('LEFT', 'KICKED')
                          AND NOT EXISTS (SELECT 1 FROM membership_history later
                                          WHERE later.club_id = h.club_id AND later.user_id = h.user_id
                                            AND later.action IN ('LEFT', 'KICKED') AND later.id > h.id)
                        """ + (before == null ? "" : " AND h.id < :before") + " ORDER BY h.id DESC LIMIT :limit")
                .param("club", club)
                .param("cutoff", Timestamp.from(clock.instant().minus(ClubQueryService.APPLICATION_TTL)))
                .params(optional(null, before, size))
                .query((rs, n) -> {
                    ids.add(rs.getLong("id"));
                    var joined = rs.getTimestamp("joined_at");
                    return new PastMember(rs.getObject("public_id", UUID.class), rs.getString("nickname"),
                            rs.getString("from_role_name"), joined == null ? null : joined.toInstant(),
                            rs.getTimestamp("created_at").toInstant());
                })
                .list();
        return page(items, ids, size);
    }

    @RequiresClubPermission(ClubPermission.MEMBER_MANAGE)
    @Transactional(readOnly = true)
    public HistoryPage<MemberRecord> members(UUID clubId, @Nullable UUID userId, @Nullable String cursor, int size) {
        long club = clubId(clubId);
        Long before = cursor == null ? null : IdCursor.decode(cursor);
        List<Long> ids = new ArrayList<>();
        List<MemberRecord> items = jdbc.sql("""
                        SELECT h.id, h.action, h.reason, h.created_at,
                               u.public_id AS user_public_id, coalesce(m.nickname, u.nickname) AS user_nickname,
                               a.public_id AS actor_public_id, coalesce(am.nickname, a.nickname) AS actor_nickname,
                               fr.public_id AS from_public_id, h.from_role_name,
                               tr.public_id AS to_public_id, h.to_role_name
                        FROM membership_history h
                        JOIN users u ON u.id = h.user_id
                        LEFT JOIN club_memberships m ON m.club_id = h.club_id AND m.user_id = h.user_id
                        LEFT JOIN users a ON a.id = h.actor_user_id
                        LEFT JOIN club_memberships am ON am.club_id = h.club_id AND am.user_id = h.actor_user_id
                        LEFT JOIN club_roles fr ON fr.id = h.from_role_id
                        LEFT JOIN club_roles tr ON tr.id = h.to_role_id
                        WHERE h.club_id = :club
                        """ + (userId == null ? "" : " AND u.public_id = :user")
                        + (before == null ? "" : " AND h.id < :before")
                        + " ORDER BY h.id DESC LIMIT :limit")
                .param("club", club)
                .params(optional(userId, before, size))
                .query((rs, n) -> {
                    ids.add(rs.getLong("id"));
                    UUID actor = rs.getObject("actor_public_id", UUID.class);
                    String from = rs.getString("from_role_name");
                    String to = rs.getString("to_role_name");
                    return new MemberRecord(MembershipAction.valueOf(rs.getString("action")),
                            new Person(rs.getObject("user_public_id", UUID.class), rs.getString("user_nickname")),
                            actor == null ? null : new Person(actor, rs.getString("actor_nickname")),
                            from == null ? null : new RoleName(rs.getObject("from_public_id", UUID.class), from),
                            to == null ? null : new RoleName(rs.getObject("to_public_id", UUID.class), to),
                            rs.getString("reason"), rs.getTimestamp("created_at").toInstant());
                })
                .list();
        return page(items, ids, size);
    }

    @RequiresClubPermission(ClubPermission.MEMBER_MANAGE)
    @Transactional(readOnly = true)
    public HistoryPage<RoleRecord> roles(UUID clubId, @Nullable String cursor, int size) {
        long club = clubId(clubId);
        Long before = cursor == null ? null : IdCursor.decode(cursor);
        List<Long> ids = new ArrayList<>();
        List<RoleRecord> items = jdbc.sql("""
                        SELECT h.id, h.action, h.role_public_id, h.name_before, h.name_after, h.created_at,
                               array_to_string(h.permissions_before, ',') AS permissions_before,
                               array_to_string(h.permissions_after, ',') AS permissions_after,
                               a.public_id AS actor_public_id, coalesce(am.nickname, a.nickname) AS actor_nickname,
                               u.public_id AS member_public_id, coalesce(um.nickname, u.nickname) AS member_nickname
                        FROM club_role_history h
                        JOIN users a ON a.id = h.actor_user_id
                        LEFT JOIN club_memberships am ON am.club_id = h.club_id AND am.user_id = h.actor_user_id
                        LEFT JOIN users u ON u.id = h.member_user_id
                        LEFT JOIN club_memberships um ON um.club_id = h.club_id AND um.user_id = h.member_user_id
                        WHERE h.club_id = :club
                        """ + (before == null ? "" : " AND h.id < :before") + " ORDER BY h.id DESC LIMIT :limit")
                .param("club", club)
                .params(optional(null, before, size))
                .query((rs, n) -> {
                    ids.add(rs.getLong("id"));
                    String nameBefore = rs.getString("name_before");
                    String nameAfter = rs.getString("name_after");
                    UUID member = rs.getObject("member_public_id", UUID.class);
                    return new RoleRecord(rs.getString("action"), rs.getObject("role_public_id", UUID.class),
                            nameBefore == null ? null : new RoleState(nameBefore,
                                    ClubRoleService.ordered(ClubRoleService.parse(rs.getString("permissions_before")))),
                            nameAfter == null ? null : new RoleState(nameAfter,
                                    ClubRoleService.ordered(ClubRoleService.parse(rs.getString("permissions_after")))),
                            new Person(rs.getObject("actor_public_id", UUID.class), rs.getString("actor_nickname")),
                            member == null ? null : new Person(member, rs.getString("member_nickname")),
                            rs.getTimestamp("created_at").toInstant());
                })
                .list();
        return page(items, ids, size);
    }

    /** size + 1개를 읽어 다음이 있으면 마지막으로 보낸 항목의 번호로 커서를 만든다 */
    private static <T> HistoryPage<T> page(List<T> items, List<Long> ids, int size) {
        if (items.size() <= size) {
            return new HistoryPage<>(items, null);
        }
        return new HistoryPage<>(items.subList(0, size), IdCursor.encode(ids.get(size - 1)));
    }

    private static Map<String, Object> optional(@Nullable UUID userId, @Nullable Long before, int size) {
        Map<String, Object> params = new HashMap<>();
        if (userId != null) {
            params.put("user", userId);
        }
        if (before != null) {
            params.put("before", before);
        }
        params.put("limit", size + 1);
        return params;
    }

    private long clubId(UUID clubId) {
        return jdbc.sql("SELECT id FROM clubs WHERE public_id = :club AND deleted_at IS NULL")
                .param("club", clubId)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
    }
}
