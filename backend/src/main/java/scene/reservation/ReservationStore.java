package scene.reservation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import scene.club.ClubAccess;
import scene.club.ClubPermission;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.time.SceneTime;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;

/**
 * 공간 · 예약 서비스가 함께 쓰는 잠금 · 조회 · 상태 일괄 변경 (ADR-009, docs reservation 4).
 * 잠금 순서: 동아리 행 {@code FOR SHARE} → 멤버십 행 {@code FOR SHARE} → 공간 행 {@code FOR UPDATE}
 * → 예약 행 {@code FOR UPDATE}. 나가기 · 강퇴(동아리 → 멤버십 {@code FOR UPDATE} → 예약)와 같은 순서다.
 * 예약 상태는 JPA 엔티티 없이 SQL로만 바꾼다 (쓰기 순서가 코드 순서 그대로 나간다).
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class ReservationStore {

    static final String VIEW_SELECT = """
            SELECT r.id, r.public_id, s.public_id AS resource_public_id, r.kind, r.status, r.starts_at, r.ends_at,
                   r.memo, r.end_reason, r.owner_user_id, u.public_id AS owner_public_id,
                   COALESCE(m.nickname, u.nickname) AS owner_nickname, rr.public_id AS recurrence_public_id,
                   s.kind AS resource_kind, r.open_to_share, r.maintenance,
                   r.reject_reason, r.reject_reason_shared, r.decided_at
            FROM reservations r
            JOIN resources s ON s.id = r.resource_id
            LEFT JOIN recurring_reservations rr ON rr.id = r.recurrence_id
            LEFT JOIN users u ON u.id = r.owner_user_id
            LEFT JOIN club_memberships m ON m.club_id = r.club_id AND m.user_id = r.owner_user_id
            """;

    private final JdbcClient jdbc;
    private final NotificationWriter notifications;
    private final ClubAccess access;

    ReservationStore(JdbcClient jdbc, NotificationWriter notifications, ClubAccess access) {
        this.jdbc = jdbc;
        this.notifications = notifications;
        this.access = access;
    }

    record ClubRow(long id, long ownerUserId) {
    }

    record ResourceRow(long id, UUID publicId, long clubId, ResourceKind kind, String name, @Nullable String notice,
            @Nullable Integer capacity, ApprovalMode approvalMode, int bookingWindowDays, @Nullable Integer maxHours,
            boolean returnRecordEnabled, boolean noticeConsentRequired, int openHour, int closeHour,
            @Nullable Integer bookingOpenWeekday, @Nullable String storagePlace, @Nullable String pickupPlace) {

        /** 예약 전에 동의를 받는 주의사항의 SHA-256. 동의를 받지 않는 공간이면 빈 값 */
        @Nullable String noticeHash() {
            return noticeConsentRequired && notice != null ? sha256(notice) : null;
        }

        /**
         * 지금 예약할 수 있는 마지막 날. 예약 검사 · 빈 시간 추천 · 공간 응답이 이 계산 하나를 쓴다.
         * 기간은 열린 날을 넣어 센다: 매일이면 오늘부터, 매주면 가장 최근의 여는 요일(오늘 포함)부터
         */
        LocalDate bookableUntil(LocalDate today) {
            if (bookingOpenWeekday == null) {
                return today.plusDays(bookingWindowDays - 1L);
            }
            // 이 칸을 모르는 앞 서버가 기간을 7일보다 줄였어도 빈 날이 생기지 않게 한다
            return today.with(TemporalAdjusters.previousOrSame(DayOfWeek.of(bookingOpenWeekday)))
                    .plusDays(Math.max(bookingWindowDays, 7) - 1L);
        }

        /** 예약의 한 시간 칸이 모두 예약 가능 시간(서울)에 드는가. 끝이 시작보다 이르면 다음 날까지 */
        boolean openDuring(Instant startsAt, Instant endsAt) {
            for (Instant t = startsAt; t.isBefore(endsAt); t = t.plus(Duration.ofHours(1))) {
                int hour = t.atZone(SceneTime.ZONE).getHour();
                boolean open = openHour < closeHour ? openHour <= hour && hour < closeHour
                        : hour >= openHour || hour < closeHour;
                if (!open) {
                    return false;
                }
            }
            return true;
        }
    }

    /** 거절 사유를 볼 수 있는 기간. 지나면 조회에서 바로 빠지고 새벽 작업이 비운다 */
    static final Duration REJECT_REASON_KEPT = Duration.ofDays(90);

    /** 예약 한 행 (뷰 + 내부 ID). 거절 사유는 뷰에 싣지 않고, 보일 곳에서 {@link #withRejectReason}으로 채운다 */
    record Row(long id, long ownerUserIdOrZero, ResourceKind resourceKind, ReservationView view,
            @Nullable String rejectReason, boolean rejectReasonShared, @Nullable Instant decidedAt) {

        /** 예약 승인 권한자에게는 모두, 담당자 본인에게는 전달한 사유만 */
        Row withRejectReason(boolean approver, Instant now) {
            String shown = visibleRejectReason(rejectReason, rejectReasonShared, decidedAt, view.mine(), approver, now);
            return new Row(id, ownerUserIdOrZero, resourceKind, view.withRejectReason(shown), rejectReason,
                    rejectReasonShared, decidedAt);
        }

        /** 아직 승인 · 거절할 수 있는 대기인가 (일괄 처리 전에도 마감이 지났으면 끝난 것으로 본다) */
        boolean openPending(Instant now) {
            return view.status() == ReservationStatus.PENDING
                    && view.startsAt().isAfter(resourceKind.openAfter(now));
        }

        @Nullable Long ownerUserId() {
            return ownerUserIdOrZero == 0 ? null : ownerUserIdOrZero;
        }
    }

    /** 상태를 한꺼번에 바꾼 행 (알림 대상) */
    record Changed(long id, @Nullable Long ownerUserId, ReservationKind kind) {
    }

    // ── 잠금 ──

    ClubRow lockClub(UUID clubPublicId) {
        return jdbc.sql("""
                        SELECT id, owner_user_id FROM clubs
                        WHERE public_id = :club AND deleted_at IS NULL FOR SHARE
                        """)
                .param("club", clubPublicId)
                .query((rs, n) -> new ClubRow(rs.getLong("id"), rs.getLong("owner_user_id")))
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
    }

    /** 권한이 필요한 쓰기의 첫 읽기: 동아리 행을 잡고 권한을 다시 본다 */
    ClubRow lockClub(UUID clubPublicId, long userId, ClubPermission permission) {
        ClubRow club = lockClub(clubPublicId);
        recheck(club, userId, permission);
        return club;
    }

    /**
     * 내 소속 행도 잡는다. 다른 사람의 소속까지 잡는 쓰기는 나를 {@link #lockActiveMembers}에 함께 넣어
     * 회원 순으로 잡은 뒤에 부른다 (내 행을 먼저 잡으면 강퇴와 교착할 수 있다)
     */
    void recheck(ClubRow club, long userId, ClubPermission permission) {
        access.recheck(club.id(), userId, permission);
    }

    /**
     * 본인이거나 승인 권한자인 쓰기(취소 · 반납)와 승인 권한자에게 더 보이는 상세: 내 소속 행을 잡고 승인 권한자인지 본다.
     * 예약 행보다 먼저 부른다 (나가기 · 강퇴와 같은 순서)
     */
    boolean lockApprover(ClubRow club, long userId) {
        return access.lockMember(club.id(), userId, ClubPermission.RESERVATION_APPROVE);
    }

    /** 잠그지 않고 읽는다 (상세) */
    ClubRow findClub(UUID clubPublicId) {
        return jdbc.sql("SELECT id, owner_user_id FROM clubs WHERE public_id = :club AND deleted_at IS NULL")
                .param("club", clubPublicId)
                .query((rs, n) -> new ClubRow(rs.getLong("id"), rs.getLong("owner_user_id")))
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
    }

    /** 공간을 잠근다. 물품이면 없는 것과 같다 */
    ResourceRow lockResource(ClubRow club, UUID resourcePublicId) {
        ResourceRow row = lockAnyResource(club, resourcePublicId);
        if (row.kind() != ResourceKind.SPACE) {
            throw new SceneException(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return row;
    }

    /** 물품을 잠근다. 공간이면 없는 것과 같다 */
    ResourceRow lockItem(ClubRow club, UUID itemPublicId) {
        return findLocked(club, itemPublicId).filter(r -> r.kind() == ResourceKind.ITEM)
                .orElseThrow(() -> new SceneException(ErrorCode.ITEM_NOT_FOUND));
    }

    /** 공간 · 물품 어느 쪽이든 (승인처럼 함께 쓰는 길) */
    ResourceRow lockAnyResource(ClubRow club, UUID resourcePublicId) {
        return findLocked(club, resourcePublicId)
                .orElseThrow(() -> new SceneException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    private Optional<ResourceRow> findLocked(ClubRow club, UUID resourcePublicId) {
        return jdbc.sql("SELECT * FROM resources WHERE club_id = :club AND public_id = :resource "
                        + "AND deleted_at IS NULL FOR UPDATE")
                .param("club", club.id())
                .param("resource", resourcePublicId)
                .query((rs, n) -> resource(rs))
                .optional();
    }

    /** 잠그지 않고 읽는다 (시간표 · 목록). 물품은 찾지 않는다 */
    ResourceRow findResource(UUID clubPublicId, UUID resourcePublicId) {
        return jdbc.sql("""
                        SELECT s.* FROM resources s JOIN clubs c ON c.id = s.club_id
                        WHERE c.public_id = :club AND c.deleted_at IS NULL
                          AND s.public_id = :resource AND s.deleted_at IS NULL AND s.kind = 'SPACE'
                        """)
                .param("club", clubPublicId)
                .param("resource", resourcePublicId)
                .query((rs, n) -> resource(rs))
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    /** 정한 순서. 0은 순서를 모르는 앞 서버가 만든 것이라 맨 뒤에 이름순으로 */
    static final String IN_ORDER = "ORDER BY s.sort_order = 0, s.sort_order, lower(s.name COLLATE \"C\"), s.id";

    /** 새로 만드는 공간 · 물품의 자리. 같은 종류의 맨 뒤 */
    static final String LAST = "(SELECT coalesce(max(sort_order), 0) + 1 FROM resources "
            + "WHERE club_id = :club AND kind = :kind AND deleted_at IS NULL)";

    /**
     * 공간이나 물품의 순서를 통째로 정한다. 지금 있는 것을 한 번씩 모두 보내야 한다:
     * 보는 사이 다른 사람이 만들거나 지웠으면 바꾸지 않고 다시 보게 한다. 동아리 행을 잡은 뒤 부른다
     */
    void reorder(ClubRow club, ResourceKind kind, List<UUID> ids) {
        List<UUID> now = jdbc.sql("SELECT public_id FROM resources WHERE club_id = :club AND kind = :kind "
                        + "AND deleted_at IS NULL ORDER BY id FOR UPDATE")
                .param("club", club.id())
                .param("kind", kind.name())
                .query(UUID.class)
                .list();
        if (now.size() != ids.size() || !Set.copyOf(now).equals(new HashSet<>(ids))) {
            throw new SceneException(ErrorCode.RESOURCES_CHANGED);
        }
        for (int i = 0; i < ids.size(); i++) {
            jdbc.sql("UPDATE resources SET sort_order = :at WHERE club_id = :club AND public_id = :resource")
                    .param("at", i + 1)
                    .param("club", club.id())
                    .param("resource", ids.get(i))
                    .update();
        }
    }

    /** 살아 있는 연습 공간 목록, 정한 순서 */
    List<ResourceRow> resources(UUID clubPublicId) {
        return jdbc.sql("""
                        SELECT s.* FROM resources s JOIN clubs c ON c.id = s.club_id
                        WHERE c.public_id = :club AND s.deleted_at IS NULL AND s.kind = 'SPACE'
                        """ + IN_ORDER)
                .param("club", clubPublicId)
                .query((rs, n) -> resource(rs))
                .list();
    }

    /** 그 동아리의 예약 행을 잠가 읽는다. 공간을 먼저 잠가야 하는 쓰기는 {@link #resourceIdOf}로 공간을 찾아 잠근 뒤 부른다 */
    Row lockReservation(ClubRow club, UUID reservationPublicId) {
        return jdbc.sql(VIEW_SELECT + " WHERE r.club_id = :club AND r.public_id = :reservation FOR UPDATE OF r")
                .param("club", club.id())
                .param("reservation", reservationPublicId)
                .query((rs, n) -> row(rs, 0))
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.RESERVATION_NOT_FOUND));
    }

    UUID resourceIdOf(ClubRow club, UUID reservationPublicId) {
        return jdbc.sql("""
                        SELECT s.public_id FROM reservations r JOIN resources s ON s.id = r.resource_id
                        WHERE r.club_id = :club AND r.public_id = :reservation
                        """)
                .param("club", club.id())
                .param("reservation", reservationPublicId)
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.RESERVATION_NOT_FOUND));
    }

    // ── 권한 · 사람 ──

    /** 예약 승인 권한자인가 (소유자 포함) */
    boolean canApprove(ClubRow club, long userId) {
        if (club.ownerUserId() == userId) {
            return true;
        }
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM club_memberships m
                                       JOIN club_role_permissions p ON p.role_id = m.role_id
                                       WHERE m.club_id = :club AND m.user_id = :user AND m.status = 'ACTIVE'
                                         AND p.permission = 'RESERVATION_APPROVE')
                        """)
                .param("club", club.id())
                .param("user", userId)
                .query(Boolean.class)
                .single();
    }

    /** 예약 승인 권한자 전원 (활동 회원 · 활동 부원, 소유자 포함) */
    List<Long> approvers(ClubRow club) {
        return jdbc.sql("""
                        SELECT m.user_id FROM club_memberships m
                        JOIN users u ON u.id = m.user_id AND u.status = 'ACTIVE'
                        WHERE m.club_id = :club AND m.status = 'ACTIVE'
                          AND (m.user_id = :owner OR EXISTS (SELECT 1 FROM club_role_permissions p
                                                             WHERE p.role_id = m.role_id
                                                               AND p.permission = 'RESERVATION_APPROVE'))
                        """)
                .param("club", club.id())
                .param("owner", club.ownerUserId())
                .query(Long.class)
                .list();
    }

    /** 회원 공개 ID → 내부 ID. 하나라도 없으면 404 {@code MEMBER_NOT_FOUND} */
    Map<UUID, Long> userIds(Collection<UUID> publicIds) {
        if (publicIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Long> ids = new HashMap<>();
        jdbc.sql("SELECT public_id, id FROM users WHERE public_id IN (:ids)")
                .param("ids", publicIds)
                .query(rs -> {
                    ids.put(rs.getObject("public_id", UUID.class), rs.getLong("id"));
                });
        if (ids.size() != new LinkedHashSet<>(publicIds).size()) {
            throw new SceneException(ErrorCode.MEMBER_NOT_FOUND);
        }
        return ids;
    }

    /**
     * 멤버십 행을 {@code FOR SHARE}(user_id 순)로 잡고, 모두 활동 회원인 활동 부원인지 본다.
     * 나가기 · 강퇴가 끝날 때까지 기다리므로, 나간 사람에게 새 예약이 붙지 않는다. 아니면 404 {@code MEMBER_NOT_FOUND}
     */
    void lockActiveMembers(ClubRow club, Collection<Long> userIds) {
        List<Long> sorted = userIds.stream().distinct().sorted().toList();
        if (sorted.isEmpty()) {
            return;
        }
        // 잠금이 기다렸다가 풀리면 바뀐 행으로 조건을 다시 본다 (READ COMMITTED). 나간 멤버십은 빠진다
        int active = jdbc.sql("""
                        SELECT m.user_id FROM club_memberships m
                        JOIN users u ON u.id = m.user_id AND u.status = 'ACTIVE'
                        WHERE m.club_id = :club AND m.user_id IN (:users) AND m.status = 'ACTIVE'
                        ORDER BY m.user_id
                        FOR SHARE OF m
                        """)
                .param("club", club.id())
                .param("users", sorted)
                .query(Long.class)
                .list()
                .size();
        if (active != sorted.size()) {
            throw new SceneException(ErrorCode.MEMBER_NOT_FOUND);
        }
    }

    /** 이 중 지금 활동 부원 (활동 회원). 부르는 쪽이 멤버십을 잠갔다 */
    Set<Long> activeAmong(ClubRow club, Collection<Long> userIds) {
        if (userIds.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(jdbc.sql("""
                        SELECT m.user_id FROM club_memberships m
                        JOIN users u ON u.id = m.user_id AND u.status = 'ACTIVE'
                        WHERE m.club_id = :club AND m.user_id IN (:users) AND m.status = 'ACTIVE'
                        """)
                .param("club", club.id())
                .param("users", userIds)
                .query(Long.class)
                .list());
    }

    /** 예약의 공간 공개 ID와 지금 상태 (잠그지 않고 읽음, 잠글 순서를 정할 때) */
    record Peek(UUID resourceId, ReservationStatus status) {
    }

    Peek peek(ClubRow club, UUID reservationPublicId) {
        return jdbc.sql("""
                        SELECT s.public_id, r.status FROM reservations r JOIN resources s ON s.id = r.resource_id
                        WHERE r.club_id = :club AND r.public_id = :reservation
                        """)
                .param("club", club.id())
                .param("reservation", reservationPublicId)
                .query((rs, n) -> new Peek(rs.getObject(1, UUID.class), ReservationStatus.valueOf(rs.getString(2))))
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.RESERVATION_NOT_FOUND));
    }

    /** 거절 사유를 볼 사람과 기간 (공간 · 물품 공통) */
    static @Nullable String visibleRejectReason(@Nullable String reason, boolean shared, @Nullable Instant decidedAt,
            boolean mine, boolean approver, Instant now) {
        boolean allowed = approver || mine && shared;
        return reason != null && allowed && decidedAt != null && decidedAt.plus(REJECT_REASON_KEPT).isAfter(now)
                ? reason : null;
    }

    // ── 겹침 ──

    /** 그 공간에서 시간이 겹치는 확정(예약 · 차단) */
    List<Row> confirmedOverlaps(long resourceId, Instant startsAt, Instant endsAt, long viewerId) {
        return jdbc.sql(VIEW_SELECT + """
                         WHERE r.resource_id = :resource AND r.status = 'CONFIRMED'
                           AND tstzrange(r.starts_at, r.ends_at, '[)')
                               && tstzrange(CAST(:startsAt AS timestamptz), CAST(:endsAt AS timestamptz), '[)')
                         ORDER BY r.starts_at, r.id
                        """)
                .param("resource", resourceId)
                .param("startsAt", utc(startsAt))
                .param("endsAt", utc(endsAt))
                .query((rs, n) -> row(rs, viewerId))
                .list();
    }

    /** 같은 공간에서 시간이 겹치는 다른 시작 전 대기 */
    List<Row> otherPending(Row target, long viewerId, Instant now) {
        return jdbc.sql(VIEW_SELECT + """
                         WHERE s.public_id = :resource AND r.status = 'PENDING' AND r.id <> :id AND r.starts_at > :now
                           AND tstzrange(r.starts_at, r.ends_at, '[)')
                               && tstzrange(CAST(:startsAt AS timestamptz), CAST(:endsAt AS timestamptz), '[)')
                         ORDER BY r.starts_at, r.id
                        """)
                .param("resource", target.view().resourceId())
                .param("id", target.id())
                .param("now", utc(now))
                .param("startsAt", utc(target.view().startsAt()))
                .param("endsAt", utc(target.view().endsAt()))
                .query((rs, n) -> row(rs, viewerId))
                .list();
    }

    /** 같은 사람의 겹치는 시작 전 대기가 있는가 (마감이 지난 대기는 일괄 처리 전이라도 세지 않는다) */
    boolean ownerHasOverlappingPending(ResourceRow resource, long ownerUserId, Instant startsAt, Instant endsAt,
            Instant now) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM reservations
                                       WHERE resource_id = :resource AND owner_user_id = :owner
                                         AND status = 'PENDING' AND starts_at > :openAfter
                                         AND tstzrange(starts_at, ends_at, '[)')
                                             && tstzrange(CAST(:startsAt AS timestamptz),
                                                          CAST(:endsAt AS timestamptz), '[)'))
                        """)
                .param("resource", resource.id())
                .param("owner", ownerUserId)
                .param("openAfter", utc(resource.kind().openAfter(now)))
                .param("startsAt", utc(startsAt))
                .param("endsAt", utc(endsAt))
                .query(Boolean.class)
                .single();
    }

    /** 동아리 안 살아 있는 공간 · 물품끼리 이름 중복 금지. resources_club_name_key와 같은 식 */
    void checkResourceName(ClubRow club, String name, @Nullable Long except) {
        boolean taken = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM resources
                                       WHERE club_id = :club AND deleted_at IS NULL AND id <> :except
                                         AND lower(name COLLATE "C") = lower(CAST(:name AS varchar) COLLATE "C"))
                        """)
                .param("club", club.id())
                .param("except", except == null ? 0L : except)
                .param("name", name)
                .query(Boolean.class)
                .single();
        if (taken) {
            throw new SceneException(ErrorCode.RESOURCE_NAME_TAKEN);
        }
    }

    // ── 쓰기 ──

    /**
     * 예약을 넣는다 (공간 · 물품 공통). 부르는 쪽이 멤버십과 공간 · 물품을 잠그고 기간을 확인했다.
     * 승인 권한자가 넣거나 바로 확정이면 확정하고 겹치는 대기를 거절한다. 알림까지 쓴다
     */
    long place(ClubRow club, ResourceRow resource, long ownerId, Collection<Long> participants, long userId,
            boolean approver, Instant startsAt, Instant endsAt, @Nullable String memo, Instant now) {
        if (!confirmedOverlaps(resource.id(), startsAt, endsAt, userId).isEmpty()) {
            throw new SceneException(ErrorCode.RESERVATION_CONFLICT);
        }
        boolean confirm = approver || resource.approvalMode() == ApprovalMode.AUTO;
        if (!confirm && ownerHasOverlappingPending(resource, ownerId, startsAt, endsAt, now)) {
            throw new SceneException(ErrorCode.RESERVATION_DUPLICATE_PENDING);
        }

        long id = insert(club, resource.id(), ReservationKind.RESERVATION,
                confirm ? ReservationStatus.CONFIRMED : ReservationStatus.PENDING, ownerId, userId,
                startsAt, endsAt, memo, now);
        addParticipants(club, id, participants);

        if (!confirm) {
            notify(approvers(club), NotificationType.RESERVATION_REQUESTED, id, ownerId, userId, now);
            return id;
        }
        notifyOwners(rejectOverlappingPending(resource.id(), startsAt, endsAt, id, userId, now),
                NotificationType.RESERVATION_REJECTED, userId, now);
        if (approver) {
            notify(List.of(ownerId), NotificationType.RESERVATION_CONFIRMED, id, ownerId, userId, now);
        } else {
            notify(approvers(club), NotificationType.RESERVATION_AUTO_CONFIRMED, id, ownerId, userId, now);
        }
        return id;
    }

    long insert(ClubRow club, long resourceId, ReservationKind kind, ReservationStatus status,
            @Nullable Long ownerUserId, long createdBy, Instant startsAt, Instant endsAt, @Nullable String memo,
            Instant now) {
        return insert(club, resourceId, kind, status, ownerUserId, createdBy, startsAt, endsAt, memo, null, now);
    }

    /** {@code recurrenceId}가 있으면 정기 회차 */
    long insert(ClubRow club, long resourceId, ReservationKind kind, ReservationStatus status,
            @Nullable Long ownerUserId, long createdBy, Instant startsAt, Instant endsAt, @Nullable String memo,
            @Nullable Long recurrenceId, Instant now) {
        boolean confirmed = status == ReservationStatus.CONFIRMED;
        return jdbc.sql("""
                        INSERT INTO reservations (club_id, resource_id, kind, status, owner_user_id, created_by_user_id,
                                                  starts_at, ends_at, memo, recurrence_id, decided_by_user_id,
                                                  decided_at, created_at, updated_at)
                        VALUES (:club, :resource, :kind, :status, :owner, :createdBy, :startsAt, :endsAt, :memo,
                                :recurrence, :decidedBy, :decidedAt, :now, :now)
                        RETURNING id
                        """)
                .param("club", club.id())
                .param("resource", resourceId)
                .param("kind", kind.name())
                .param("status", status.name())
                .param("owner", ownerUserId)
                .param("createdBy", createdBy)
                .param("startsAt", utc(startsAt))
                .param("endsAt", utc(endsAt))
                .param("memo", memo)
                .param("recurrence", recurrenceId)
                .param("decidedBy", confirmed ? createdBy : null)
                .param("decidedAt", confirmed ? utc(now) : null)
                .param("now", utc(now))
                .query(Long.class)
                .single();
    }

    /** 방금 넣은 공간 예약에 동의한 주의사항과 함께 쓰기 표시를 남긴다 */
    void mark(long reservationId, @Nullable String agreedNoticeHash, boolean openToShare, Instant now) {
        jdbc.sql("""
                        UPDATE reservations
                        SET notice_agreed_at = :agreedAt, notice_agreed_hash = :hash, open_to_share = :share
                        WHERE id = :id
                        """)
                .param("agreedAt", agreedNoticeHash == null ? null : utc(now))
                .param("hash", agreedNoticeHash)
                .param("share", openToShare)
                .param("id", reservationId)
                .update();
    }

    /** 한 행의 상태를 바꾼다. 부르는 쪽이 그 행을 잠그고 지금 상태를 확인했다 */
    void decide(long reservationId, ReservationStatus status, @Nullable EndReason reason, long actorId,
            Instant now) {
        jdbc.sql("""
                        UPDATE reservations
                        SET status = :status, end_reason = :reason, decided_by_user_id = :actor, decided_at = :now,
                            updated_at = :now
                        WHERE id = :id
                        """)
                .param("status", status.name())
                .param("reason", reason == null ? null : reason.name())
                .param("actor", actorId)
                .param("now", utc(now))
                .param("id", reservationId)
                .update();
    }

    /**
     * 그 공간에서 시간이 겹치는 대기를 '다른 예약 확정'으로 거절한다 ({@code exceptId}는 방금 확정한 행).
     * 부르는 쪽은 확정 변경을 먼저 보냈다 (SQL이라 순서 그대로)
     */
    List<Changed> rejectOverlappingPending(long resourceId, Instant startsAt, Instant endsAt, long exceptId,
            long actorId, Instant now) {
        return jdbc.sql("""
                        UPDATE reservations
                        SET status = 'REJECTED', end_reason = 'OVERLAPPED', decided_by_user_id = :actor,
                            decided_at = :now, updated_at = :now
                        WHERE resource_id = :resource AND status = 'PENDING' AND id <> :except
                          AND tstzrange(starts_at, ends_at, '[)')
                              && tstzrange(CAST(:startsAt AS timestamptz), CAST(:endsAt AS timestamptz), '[)')
                        RETURNING id, owner_user_id, kind
                        """)
                .param("actor", actorId)
                .param("now", utc(now))
                .param("resource", resourceId)
                .param("except", exceptId)
                .param("startsAt", utc(startsAt))
                .param("endsAt", utc(endsAt))
                .query((rs, n) -> changed(rs))
                .list();
    }

    /** 그 공간에서 시간이 겹치는 확정 예약(차단 빼고)을 취소한다 */
    List<Changed> cancelOverlappingConfirmed(long resourceId, Instant startsAt, Instant endsAt, EndReason reason,
            long actorId, Instant now) {
        return jdbc.sql("""
                        UPDATE reservations
                        SET status = 'CANCELED', end_reason = :reason, decided_by_user_id = :actor,
                            decided_at = :now, updated_at = :now
                        WHERE resource_id = :resource AND status = 'CONFIRMED' AND kind = 'RESERVATION'
                          AND tstzrange(starts_at, ends_at, '[)')
                              && tstzrange(CAST(:startsAt AS timestamptz), CAST(:endsAt AS timestamptz), '[)')
                        RETURNING id, owner_user_id, kind
                        """)
                .param("reason", reason.name())
                .param("actor", actorId)
                .param("now", utc(now))
                .param("resource", resourceId)
                .param("startsAt", utc(startsAt))
                .param("endsAt", utc(endsAt))
                .query((rs, n) -> changed(rs))
                .list();
    }

    /**
     * 차단 · 점검을 넣을 자리를 비운다. {@code overlaps}(겹치는 확정 예약)가 모두 {@code confirmed}(확인한 목록)에
     * 있어야 하고, 아니면 409 {@code BLOCK_OVERLAPS} + 겹치는 예약 목록. 확정은 취소, 대기는 거절하고 알린다
     */
    void clearForBlock(ResourceRow resource, Instant startsAt, Instant endsAt, List<Row> overlaps,
            Collection<UUID> confirmed, long userId, Instant now) {
        if (!confirmed.containsAll(overlaps.stream().map(r -> r.view().reservationId()).toList())) {
            throw new SceneException(ErrorCode.BLOCK_OVERLAPS, Map.of("reservations", views(overlaps)));
        }
        notifyOwners(cancelOverlappingConfirmed(resource.id(), startsAt, endsAt, EndReason.BLOCKED, userId, now),
                NotificationType.RESERVATION_CANCELED, userId, now);
        notifyOwners(rejectOverlappingPending(resource.id(), startsAt, endsAt, 0L, userId, now),
                NotificationType.RESERVATION_REJECTED, userId, now);
    }

    /** 그 공간 · 물품의 시작 전 대기 · 확정(차단 포함)을 모두 취소한다. 물품은 오늘 시작하는 대기도 */
    List<Changed> cancelFuture(ResourceRow resource, EndReason reason, long actorId, Instant now) {
        return jdbc.sql("""
                        UPDATE reservations
                        SET status = 'CANCELED', end_reason = :reason, decided_by_user_id = :actor,
                            decided_at = :now, updated_at = :now
                        WHERE resource_id = :resource AND status IN ('PENDING', 'CONFIRMED')
                          AND starts_at > CASE status WHEN 'PENDING' THEN CAST(:openAfter AS timestamptz)
                                                      ELSE CAST(:now AS timestamptz) END
                        RETURNING id, owner_user_id, kind
                        """)
                .param("reason", reason.name())
                .param("actor", actorId)
                .param("now", utc(now))
                .param("openAfter", utc(resource.kind().openAfter(now)))
                .param("resource", resource.id())
                .query((rs, n) -> changed(rs))
                .list();
    }

    void addParticipants(ClubRow club, long reservationId, Collection<Long> userIds) {
        for (long user : userIds) {
            jdbc.sql("""
                            INSERT INTO reservation_participants (club_id, reservation_id, user_id)
                            VALUES (:club, :reservation, :user) ON CONFLICT DO NOTHING
                            """)
                    .param("club", club.id())
                    .param("reservation", reservationId)
                    .param("user", user)
                    .update();
        }
    }

    boolean removeParticipant(long reservationId, long userId) {
        return jdbc.sql("DELETE FROM reservation_participants WHERE reservation_id = :reservation AND user_id = :user")
                .param("reservation", reservationId)
                .param("user", userId)
                .update() > 0;
    }

    void changeOwner(long reservationId, long ownerUserId, Instant now) {
        jdbc.sql("UPDATE reservations SET owner_user_id = :owner, updated_at = :now WHERE id = :id")
                .param("owner", ownerUserId)
                .param("now", utc(now))
                .param("id", reservationId)
                .update();
    }

    ReservationView view(long reservationId, long viewerId) {
        return views(jdbc.sql(VIEW_SELECT + " WHERE r.id = :id")
                .param("id", reservationId)
                .query((rs, n) -> row(rs, viewerId))
                .list()).getFirst();
    }

    /** 함께하는 사람을 채운 뷰 (예약 ID들로 한 번 더 읽는다) */
    List<ReservationView> views(List<Row> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, List<ReservationView.ReservationOwner>> people = new HashMap<>();
        jdbc.sql("""
                        SELECT p.reservation_id, u.public_id, COALESCE(m.nickname, u.nickname) AS nickname
                        FROM reservation_participants p
                        JOIN users u ON u.id = p.user_id
                        LEFT JOIN club_memberships m ON m.club_id = p.club_id AND m.user_id = p.user_id
                        WHERE p.reservation_id IN (:ids)
                        ORDER BY p.reservation_id, p.created_at, p.user_id
                        """)
                .param("ids", rows.stream().map(Row::id).toList())
                .query(rs -> {
                    people.computeIfAbsent(rs.getLong("reservation_id"), k -> new ArrayList<>())
                            .add(new ReservationView.ReservationOwner(rs.getObject("public_id", UUID.class),
                                    rs.getString("nickname")));
                });
        return rows.stream().map(r -> r.view().withParticipants(people.getOrDefault(r.id(), List.of()))).toList();
    }

    /** 예약의 담당자 + 함께하는 사람 (탈퇴 회원 빼고) */
    List<Long> people(long reservationId) {
        return jdbc.sql("""
                        SELECT u.id FROM reservations r JOIN users u ON u.id = r.owner_user_id
                        WHERE r.id = :id AND u.status <> 'WITHDRAWN'
                        UNION
                        SELECT u.id FROM reservation_participants p JOIN users u ON u.id = p.user_id
                        WHERE p.reservation_id = :id AND u.status <> 'WITHDRAWN'
                        """)
                .param("id", reservationId)
                .query(Long.class)
                .list();
    }

    // ── 알림 ──

    void notify(Collection<Long> recipients, NotificationType type, long reservationId, @Nullable Long subjectUserId,
            @Nullable Long actorId, Instant now) {
        List<Long> to = recipients.stream().filter(Objects::nonNull).filter(u -> !u.equals(actorId)).distinct()
                .toList();
        if (!to.isEmpty()) {
            notifications.write(to, type, NotificationTarget.reservation(reservationId), subjectUserId, actorId, now);
        }
    }

    /** 담당자 · 함께하는 사람에게 (그 일을 한 사람은 빼고) */
    void notifyPeople(long reservationId, NotificationType type, @Nullable Long subjectUserId, @Nullable Long actorId,
            Instant now) {
        notify(people(reservationId), type, reservationId, subjectUserId, actorId, now);
    }

    /** 상태를 한꺼번에 바꾼 예약들의 담당자 · 함께하는 사람에게 (차단 · 그 일을 한 사람에게는 보내지 않는다) */
    void notifyOwners(List<Changed> changed, NotificationType type, long actorId, Instant now) {
        for (Changed c : changed) {
            if (c.kind() == ReservationKind.RESERVATION) {
                notifyPeople(c.id(), type, c.ownerUserId(), actorId, now);
            }
        }
    }

    // ── 매핑 ──

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class).toInstant();
    }

    static Row row(ResultSet rs, long viewerId) throws SQLException {
        long owner = rs.getLong("owner_user_id");
        UUID ownerPublicId = rs.getObject("owner_public_id", UUID.class);
        String reason = rs.getString("end_reason");
        ReservationView view = new ReservationView(
                rs.getObject("public_id", UUID.class),
                rs.getObject("resource_public_id", UUID.class),
                ReservationKind.valueOf(rs.getString("kind")),
                ReservationStatus.valueOf(rs.getString("status")),
                instant(rs, "starts_at"),
                instant(rs, "ends_at"),
                rs.getString("memo"),
                ownerPublicId == null ? null
                        : new ReservationView.ReservationOwner(ownerPublicId, rs.getString("owner_nickname")),
                reason == null ? null : EndReason.valueOf(reason),
                rs.getObject("recurrence_public_id", UUID.class),
                List.of(),
                owner != 0 && owner == viewerId,
                rs.getBoolean("open_to_share"),
                rs.getBoolean("maintenance"),
                null);
        OffsetDateTime decided = rs.getObject("decided_at", OffsetDateTime.class);
        return new Row(rs.getLong("id"), owner, ResourceKind.valueOf(rs.getString("resource_kind")), view,
                rs.getString("reject_reason"), rs.getBoolean("reject_reason_shared"),
                decided == null ? null : decided.toInstant());
    }

    static Changed changed(ResultSet rs) throws SQLException {
        long owner = rs.getLong("owner_user_id");
        return new Changed(rs.getLong("id"), rs.wasNull() ? null : owner,
                ReservationKind.valueOf(rs.getString("kind")));
    }

    private static ResourceRow resource(ResultSet rs) throws SQLException {
        int capacity = rs.getInt("capacity");
        Integer cap = rs.wasNull() ? null : capacity;
        int maxHours = rs.getInt("max_hours");
        Integer max = rs.wasNull() ? null : maxHours;
        return new ResourceRow(rs.getLong("id"), rs.getObject("public_id", UUID.class), rs.getLong("club_id"),
                ResourceKind.valueOf(rs.getString("kind")), rs.getString("name"), rs.getString("notice"), cap,
                ApprovalMode.valueOf(rs.getString("approval_mode")), rs.getInt("booking_window_days"), max,
                rs.getBoolean("return_record_enabled"), rs.getBoolean("notice_consent_required"),
                rs.getInt("open_hour"), rs.getInt("close_hour"), rs.getObject("booking_open_weekday", Integer.class),
                rs.getString("storage_place"),
                rs.getString("pickup_place"));
    }
}
