package scene.reservation;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.block.UserBlocks;
import scene.club.ClubPermission;
import scene.club.RequiresClubMember;
import scene.club.RequiresClubPermission;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.time.SceneTime;
import scene.notification.NotificationType;

/**
 * 연습 공간 예약 · 승인 · 거절 · 취소 · 차단 시간 · 시간표 (FN-3, ADR-009).
 * 점유를 늘리는 쓰기(신청 · 승인 · 차단)는 공간 행을 잠그고, 확정끼리 겹침은 배타 제약이 마지막으로 막는다.
 */
@Service
public class ReservationService {

    /** 일반 예약 한 번의 상한 (설정을 비운 공간에서 며칠을 잡는 실수를 막는다) */
    static final Duration MAX_RESERVATION = Duration.ofHours(24);
    static final Duration MAX_BLOCK = Duration.ofDays(366);
    static final int MAX_TIMETABLE_DAYS = 31;
    static final int MAX_PARTICIPANTS = 20;
    static final int MAX_PENDING_LIST = 200;
    static final int MAX_UPCOMING = 20;

    private final ReservationStore store;
    private final ReservationReturnService returns;
    private final UserBlocks blocks;
    private final JdbcClient jdbc;
    private final Clock clock;

    ReservationService(ReservationStore store, ReservationReturnService returns, UserBlocks blocks, JdbcClient jdbc,
            Clock clock) {
        this.store = store;
        this.returns = returns;
        this.blocks = blocks;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** 예약 신청. {@code ownerId}가 다른 사람이면 대리 예약. {@code participantIds}는 함께하는 사람 */
    public record NewReservation(UUID resourceId, Instant startsAt, Instant endsAt, @Nullable String memo,
            @Nullable UUID ownerId, Set<UUID> participantIds, @Nullable String agreedNoticeHash,
            boolean openToShare) {
    }

    /** 차단 시간. {@code cancelReservationIds}는 앞 409 응답에서 확인한 겹치는 예약들 */
    public record NewBlock(Instant startsAt, Instant endsAt, @Nullable String memo, Set<UUID> cancelReservationIds) {
    }

    @RequiresClubMember
    @Transactional(readOnly = true)
    public Timetable timetable(UUID clubId, long userId, UUID resourceId, LocalDate from, LocalDate to) {
        long days = ChronoUnit.DAYS.between(from, to);
        if (days < 0 || days >= MAX_TIMETABLE_DAYS) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        ReservationStore.ResourceRow resource = store.findResource(clubId, resourceId);
        Instant now = clock.instant();
        return new Timetable(store.views(jdbc.sql(ReservationStore.VIEW_SELECT + """
                         WHERE r.resource_id = :resource
                           AND (r.status = 'CONFIRMED' OR (r.status = 'PENDING' AND r.starts_at > :now))
                           AND r.starts_at < :to AND r.ends_at > :from
                         ORDER BY r.starts_at, r.id
                        """)
                .param("resource", resource.id())
                .param("now", ReservationStore.utc(now))
                .param("from", ReservationStore.utc(SceneTime.startOf(from)))
                .param("to", ReservationStore.utc(SceneTime.startOf(to.plusDays(1))))
                .query((rs, n) -> ReservationStore.row(rs, userId))
                .list()));
    }

    @RequiresClubPermission(ClubPermission.RESERVATION_CREATE)
    @Transactional
    public ReservationView create(UUID clubId, long userId, NewReservation input) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId);
        boolean approver = store.canApprove(club, userId);
        if (input.ownerId() != null && !approver) {
            throw new SceneException(ErrorCode.FORBIDDEN);
        }
        if (input.participantIds().size() > MAX_PARTICIPANTS) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        long ownerId = input.ownerId() == null ? userId : store.userIds(Set.of(input.ownerId())).get(input.ownerId());
        Set<Long> participants = new HashSet<>(store.userIds(input.participantIds()).values());
        participants.remove(ownerId);
        Set<Long> people = new HashSet<>(participants);
        people.add(ownerId);
        checkNotBlocked(userId, people);
        people.add(userId);
        // 멤버십 → 공간 순서 (나가기 · 강퇴와 같은 순서)
        store.lockActiveMembers(club, people);
        store.recheck(club, userId, ClubPermission.RESERVATION_CREATE);
        ReservationStore.ResourceRow resource = store.lockResource(club, input.resourceId());

        checkSlot(input.startsAt(), input.endsAt(), now);
        Duration length = Duration.between(input.startsAt(), input.endsAt());
        if (length.compareTo(MAX_RESERVATION) > 0) {
            throw new SceneException(ErrorCode.RESERVATION_TOO_LONG);
        }
        if (!approver) {
            if (resource.maxHours() != null && length.compareTo(Duration.ofHours(resource.maxHours())) > 0) {
                throw new SceneException(ErrorCode.RESERVATION_TOO_LONG);
            }
            if (SceneTime.date(input.startsAt()).isAfter(resource.bookableUntil(SceneTime.date(now)))) {
                throw new SceneException(ErrorCode.OUTSIDE_BOOKING_WINDOW);
            }
            if (!resource.openDuring(input.startsAt(), input.endsAt())) {
                throw new SceneException(ErrorCode.RESERVATION_OUTSIDE_HOURS);
            }
        }
        // 주의사항 동의도 승인 권한자에게는 묻지 않는다. 본 글이 지금 글과 다르면 다시 받는다
        String notice = approver ? null : resource.noticeHash();
        if (notice != null && !notice.equals(input.agreedNoticeHash())) {
            throw new SceneException(input.agreedNoticeHash() == null ? ErrorCode.RESERVATION_NOTICE_REQUIRED
                    : ErrorCode.RESERVATION_NOTICE_CHANGED);
        }

        long id = store.place(club, resource, ownerId, participants, userId, approver, input.startsAt(),
                input.endsAt(), input.memo(), now);
        if (notice != null || input.openToShare()) {
            store.mark(id, notice, input.openToShare(), now);
        }
        return store.view(id, userId);
    }

    /** 대기 → 확정. 겹치는 다른 대기는 같은 트랜잭션에서 거절된다 */
    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public ReservationView approve(UUID clubId, long userId, UUID reservationId) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId, userId, ClubPermission.RESERVATION_APPROVE);
        ReservationStore.ResourceRow resource = store.lockAnyResource(club, store.resourceIdOf(club, reservationId));
        ReservationStore.Row target = pending(club, reservationId, now);
        ReservationView view = target.view();
        if (!store.confirmedOverlaps(resource.id(), view.startsAt(), view.endsAt(), userId).isEmpty()) {
            throw new SceneException(ErrorCode.RESERVATION_CONFLICT);
        }
        // 확정을 먼저 보내고(SQL이라 순서 그대로), 겹치는 대기를 거절한다. 방금 확정한 행은 조건으로 뺀다
        store.decide(target.id(), ReservationStatus.CONFIRMED, null, userId, now);
        store.notifyOwners(store.rejectOverlappingPending(resource.id(), view.startsAt(), view.endsAt(), target.id(),
                userId, now), NotificationType.RESERVATION_REJECTED, userId, now);
        store.notify(List.of(target.ownerUserIdOrZero()), NotificationType.RESERVATION_CONFIRMED, target.id(),
                target.ownerUserId(), userId, now);
        return store.view(target.id(), userId);
    }

    /** 거절. {@code reason}은 {@code shareReason}일 때만 신청자에게 보인다. 알림에는 넣지 않는다 */
    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public ReservationView reject(UUID clubId, long userId, UUID reservationId, @Nullable String reason,
            boolean shareReason) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId, userId, ClubPermission.RESERVATION_APPROVE);
        ReservationStore.Row target = pending(club, reservationId, now);
        store.decide(target.id(), ReservationStatus.REJECTED, EndReason.REJECTED_BY_APPROVER, userId, now);
        if (reason != null) {
            jdbc.sql("UPDATE reservations SET reject_reason = :reason, reject_reason_shared = :shared WHERE id = :id")
                    .param("reason", reason)
                    .param("shared", shareReason)
                    .param("id", target.id())
                    .update();
        }
        store.notifyPeople(target.id(), NotificationType.RESERVATION_REJECTED, target.ownerUserId(), userId, now);
        return store.view(target.id(), userId).withRejectReason(reason);
    }

    /** 잘못 적었거나 남의 개인정보가 든 거절 사유를 지운다. 없으면 그대로 (공간 · 물품) */
    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public void deleteRejectReason(UUID clubId, long userId, UUID reservationId) {
        ReservationStore.ClubRow club = store.lockClub(clubId, userId, ClubPermission.RESERVATION_APPROVE);
        ReservationStore.Row target = store.lockReservation(club, reservationId);
        jdbc.sql("UPDATE reservations SET reject_reason = NULL, reject_reason_shared = false WHERE id = :id")
                .param("id", target.id())
                .update();
    }

    /** 거절하고 90일 지난 사유를 비운다. 처리방침 2절의 보유 기간 */
    @Transactional
    public int clearExpiredRejectReasons() {
        return jdbc.sql("""
                        UPDATE reservations SET reject_reason = NULL, reject_reason_shared = false
                        WHERE reject_reason IS NOT NULL AND decided_at <= :cutoff
                        """)
                .param("cutoff", ReservationStore.utc(clock.instant().minus(ReservationStore.REJECT_REASON_KEPT)))
                .update();
    }

    /** 담당자 본인 또는 예약 승인 권한자가 시작 전 대기 · 확정을 취소한다. 차단 시간은 차단 API로만 */
    @RequiresClubMember
    @Transactional
    public ReservationView cancel(UUID clubId, long userId, UUID reservationId) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId);
        boolean approver = store.lockApprover(club, userId);
        ReservationStore.Row target = store.lockReservation(club, reservationId);
        ReservationView view = target.view();
        if (view.kind() != ReservationKind.RESERVATION) {
            throw new SceneException(ErrorCode.RESERVATION_NOT_FOUND);
        }
        boolean own = target.ownerUserIdOrZero() == userId;
        if (!own && !approver) {
            throw new SceneException(ErrorCode.FORBIDDEN);
        }
        // 물품은 시작일부터 확정을 취소할 수 없다 (가져간 뒤에는 반납만)
        boolean upcoming = view.status() == ReservationStatus.CONFIRMED && view.startsAt().isAfter(now);
        if (!upcoming && !target.openPending(now)) {
            throw new SceneException(ErrorCode.RESERVATION_STATE_CHANGED);
        }
        store.decide(target.id(), ReservationStatus.CANCELED,
                own ? EndReason.CANCELED_BY_OWNER : EndReason.CANCELED_BY_APPROVER, userId, now);
        store.notifyPeople(target.id(), NotificationType.RESERVATION_CANCELED, target.ownerUserId(), userId, now);
        return store.view(target.id(), userId);
    }

    /** 함께하는 사람에서 빠지기 (시작 전 대기 · 확정만, 알림 없음) */
    @RequiresClubMember
    @Transactional
    public void leaveReservation(UUID clubId, long userId, UUID reservationId) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId);
        ReservationStore.Row target = store.lockReservation(club, reservationId);
        // 지운 행이 없으면 내가 함께하는 사람이 아니다. 아래 409면 트랜잭션이 되돌린다
        if (!store.removeParticipant(target.id(), userId)) {
            throw new SceneException(ErrorCode.RESERVATION_NOT_FOUND);
        }
        ReservationView view = target.view();
        if (view.status() != ReservationStatus.PENDING && view.status() != ReservationStatus.CONFIRMED
                || !view.startsAt().isAfter(now)) {
            throw new SceneException(ErrorCode.RESERVATION_STATE_CHANGED);
        }
    }

    /**
     * 담당자 바꾸기 (시작 전 대기 · 확정 · 일반 예약). 새 담당자가 함께하는 사람이면 그 행을 지운다.
     * 대기면 같은 사람의 겹치는 대기를 막기 위해 공간 행을 먼저 잡는다 (잠그지 않고 읽은 상태로 정함)
     */
    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public ReservationView changeOwner(UUID clubId, long userId, UUID reservationId, UUID newOwnerId) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId);
        long newOwner = store.userIds(Set.of(newOwnerId)).get(newOwnerId);
        store.lockActiveMembers(club, List.of(userId, newOwner));
        store.recheck(club, userId, ClubPermission.RESERVATION_APPROVE);
        ReservationStore.Peek peek = store.peek(club, reservationId);
        ReservationStore.@Nullable ResourceRow resource = peek.status() == ReservationStatus.PENDING
                ? store.lockAnyResource(club, peek.resourceId()) : null;
        ReservationStore.Row target = store.lockReservation(club, reservationId);
        ReservationView view = target.view();
        if (view.kind() != ReservationKind.RESERVATION || target.resourceKind() != ResourceKind.SPACE) {
            throw new SceneException(ErrorCode.RESERVATION_NOT_FOUND);
        }
        if (view.status() != peek.status() || !view.startsAt().isAfter(now)
                || view.status() != ReservationStatus.PENDING && view.status() != ReservationStatus.CONFIRMED) {
            throw new SceneException(ErrorCode.RESERVATION_STATE_CHANGED);
        }
        if (target.ownerUserIdOrZero() == newOwner) {
            return store.view(target.id(), userId);
        }
        checkNotBlocked(userId, Set.of(newOwner));
        if (resource != null
                && store.ownerHasOverlappingPending(resource, newOwner, view.startsAt(), view.endsAt(), now)) {
            throw new SceneException(ErrorCode.RESERVATION_DUPLICATE_PENDING);
        }
        store.changeOwner(target.id(), newOwner, now);
        store.removeParticipant(target.id(), newOwner);
        store.notify(List.of(newOwner), NotificationType.RESERVATION_ASSIGNED, target.id(), newOwner, userId, now);
        return store.view(target.id(), userId);
    }

    /** 나를 차단한 사람은 고르는 목록에 나오지 않는다: 담당자로도 함께 쓰는 사람으로도 부원이 아닌 것과 같은 답 */
    private void checkNotBlocked(long userId, Set<Long> people) {
        if (!blocks.blockersOf(userId, people).isEmpty()) {
            throw new SceneException(ErrorCode.MEMBER_NOT_FOUND);
        }
    }

    /**
     * 예약 한 건 (대기 · 확정 · 거절 · 취소 · 차단). 알림을 눌러 열 때 쓴다.
     * 물품 예약은 {@link ItemReservationService#detail}. 공간은 지웠어도 찾는다 ({@code resources.deleted_at} 조건 없음, 다가오는 일정과 다른 점)
     */
    @RequiresClubMember
    @Transactional
    public ReservationDetail detail(UUID clubId, long userId, UUID reservationId) {
        ReservationStore.ClubRow club = store.lockClub(clubId);
        boolean approver = store.lockApprover(club, userId);
        ReservationStore.Row row = jdbc.sql(ReservationStore.VIEW_SELECT + """
                         WHERE r.club_id = :club AND r.public_id = :id AND s.kind = 'SPACE'
                        """)
                .param("club", club.id())
                .param("id", reservationId)
                .query((rs, n) -> ReservationStore.row(rs, userId))
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.RESERVATION_NOT_FOUND));
        String resourceName = jdbc.sql("SELECT name FROM resources WHERE public_id = :id")
                .param("id", row.view().resourceId())
                .query(String.class)
                .single();
        ReservationReturnService.ForViewer returned = returns.forViewer(club, row, userId);
        Instant now = clock.instant();
        return new ReservationDetail(store.views(List.of(row.withRejectReason(approver, now))).getFirst(),
                resourceName, returned.record(), returned.writable(),
                approver && row.openPending(now) ? store.views(store.otherPending(row, userId, now)) : List.of());
    }

    /** 내 다가오는 일정: 끝나지 않은 확정 + 시작 전 대기 (활동 부원인 살아 있는 동아리 · 공간만). 기록을 남길 끝난 예약도 함께 */
    @Transactional(readOnly = true)
    public UpcomingReservations upcoming(long userId) {
        Instant now = clock.instant();
        return new UpcomingReservations(
                mine(userId, ReservationBrowseService.UPCOMING_MINE + " ORDER BY r.starts_at, r.id", now),
                // 기간은 ReservationReturnService의 쓰기 기준과 같다: 끝난 시각부터 24시간 전까지
                mine(userId, """
                        r.status = 'CONFIRMED' AND r.owner_user_id = :me AND s.return_record_enabled
                          AND r.ends_at <= :now
                          AND r.ends_at > CAST(:now AS timestamptz) - make_interval(hours => %d)
                          AND NOT EXISTS (SELECT 1 FROM reservation_returns rt WHERE rt.reservation_id = r.id)
                        ORDER BY r.ends_at DESC, r.id DESC
                        """.formatted(ReservationReturnService.WRITE_WINDOW.toHours()), now),
                lastReserved(userId));
    }

    /**
     * 가장 최근에 내가 직접 예약한 공간 (홈 바로가기). 취소 · 거절된 것도 센다: 어디를 쓰려 했는지가 기준.
     * 대리 예약과 정기 회차, 나간 동아리와 지운 공간은 뺀다
     */
    private UpcomingReservations.@Nullable LastReserved lastReserved(long userId) {
        return jdbc.sql("""
                        SELECT c.public_id AS club_id, c.name AS club_name, s.public_id AS resource_id,
                               s.name AS resource_name
                        FROM reservations r
                        JOIN resources s ON s.id = r.resource_id AND s.kind = 'SPACE' AND s.deleted_at IS NULL
                        JOIN clubs c ON c.id = r.club_id AND c.deleted_at IS NULL
                        JOIN club_memberships me ON me.club_id = r.club_id AND me.user_id = :me AND me.status = 'ACTIVE'
                        WHERE r.owner_user_id = :me AND r.created_by_user_id = :me AND r.recurrence_id IS NULL
                          AND r.kind = 'RESERVATION'
                        ORDER BY r.created_at DESC, r.id DESC LIMIT 1
                        """)
                .param("me", userId)
                .query(UpcomingReservations.LastReserved.class)
                .optional()
                .orElse(null);
    }

    private List<UpcomingReservations.UpcomingReservation> mine(long userId, String where, Instant now) {
        record Item(ReservationStore.Row row, UUID clubId, String clubName, String resourceName) {
        }
        List<Item> items = jdbc.sql("""
                        SELECT r.id, r.public_id, s.public_id AS resource_public_id, r.kind, r.status, r.starts_at,
                               r.ends_at, r.memo, r.end_reason, r.owner_user_id, u.public_id AS owner_public_id,
                               COALESCE(m.nickname, u.nickname) AS owner_nickname,
                               c.public_id AS club_public_id, c.name AS club_name, s.name AS resource_name,
                               rr.public_id AS recurrence_public_id, s.kind AS resource_kind, r.open_to_share,
                               r.maintenance, r.reject_reason, r.reject_reason_shared, r.decided_at
                        FROM reservations r
                        LEFT JOIN recurring_reservations rr ON rr.id = r.recurrence_id
                        JOIN resources s ON s.id = r.resource_id
                        JOIN clubs c ON c.id = r.club_id AND c.deleted_at IS NULL
                        JOIN club_memberships me ON me.club_id = r.club_id AND me.user_id = :me AND me.status = 'ACTIVE'
                        LEFT JOIN users u ON u.id = r.owner_user_id
                        LEFT JOIN club_memberships m ON m.club_id = r.club_id AND m.user_id = r.owner_user_id
                        WHERE r.kind = 'RESERVATION' AND s.kind = 'SPACE' AND %s
                        LIMIT :limit
                        """.formatted(where))
                .param("me", userId)
                .param("now", ReservationStore.utc(now))
                .param("limit", MAX_UPCOMING)
                .query((rs, n) -> new Item(ReservationStore.row(rs, userId), rs.getObject("club_public_id", UUID.class),
                        rs.getString("club_name"), rs.getString("resource_name")))
                .list();
        List<ReservationView> views = store.views(items.stream().map(Item::row).toList());
        return IntStream.range(0, items.size())
                .mapToObj(i -> new UpcomingReservations.UpcomingReservation(views.get(i),
                        new UpcomingReservations.UpcomingClub(items.get(i).clubId(), items.get(i).clubName()),
                        items.get(i).resourceName()))
                .toList();
    }

    /** 시작 전 승인 대기, 시작 순 */
    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional(readOnly = true)
    public ReservationList pendingReservations(UUID clubId, long userId) {
        return new ReservationList(store.views(jdbc.sql(ReservationStore.VIEW_SELECT + """
                         WHERE r.club_id = (SELECT id FROM clubs WHERE public_id = :club AND deleted_at IS NULL)
                           AND r.status = 'PENDING' AND r.starts_at > :now AND s.deleted_at IS NULL
                           AND s.kind = 'SPACE'
                         ORDER BY r.starts_at, r.id
                         LIMIT :limit
                        """)
                .param("club", clubId)
                .param("now", ReservationStore.utc(clock.instant()))
                .param("limit", MAX_PENDING_LIST)
                .query((rs, n) -> ReservationStore.row(rs, userId))
                .list()));
    }

    /**
     * 차단 시간. 겹치는 확정 예약이 있는데 확인한 목록({@code cancelReservationIds})에 없는 것이 있으면
     * 409 {@code BLOCK_OVERLAPS} + 겹치는 예약 목록. 모두 확인했으면 그 예약을 취소 · 겹치는 대기를 거절한 뒤 넣는다
     */
    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public ReservationView block(UUID clubId, long userId, UUID resourceId, NewBlock input) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId, userId, ClubPermission.RESERVATION_APPROVE);
        ReservationStore.ResourceRow resource = store.lockResource(club, resourceId);
        checkSlot(input.startsAt(), input.endsAt(), now);
        if (Duration.between(input.startsAt(), input.endsAt()).compareTo(MAX_BLOCK) > 0) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }

        List<ReservationStore.Row> overlaps = store.confirmedOverlaps(resource.id(), input.startsAt(),
                input.endsAt(), userId);
        if (overlaps.stream().anyMatch(r -> r.view().kind() == ReservationKind.BLOCK)) {
            throw new SceneException(ErrorCode.RESERVATION_CONFLICT);
        }
        // 취소 · 거절을 넣기 전에 보낸다 (넣을 때 배타 제약이 검사한다)
        store.clearForBlock(resource, input.startsAt(), input.endsAt(), overlaps, input.cancelReservationIds(),
                userId, now);
        long id = store.insert(club, resource.id(), ReservationKind.BLOCK, ReservationStatus.CONFIRMED, null, userId,
                input.startsAt(), input.endsAt(), input.memo(), now);
        return store.view(id, userId);
    }

    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public void unblock(UUID clubId, long userId, UUID resourceId, UUID reservationId) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId, userId, ClubPermission.RESERVATION_APPROVE);
        ReservationStore.Row target = store.lockReservation(club, reservationId);
        ReservationView view = target.view();
        if (view.kind() != ReservationKind.BLOCK || !view.resourceId().equals(resourceId)) {
            throw new SceneException(ErrorCode.RESERVATION_NOT_FOUND);
        }
        if (view.status() != ReservationStatus.CONFIRMED || !view.endsAt().isAfter(now)) {
            throw new SceneException(ErrorCode.RESERVATION_STATE_CHANGED);
        }
        store.decide(target.id(), ReservationStatus.CANCELED, EndReason.CANCELED_BY_APPROVER, userId, now);
    }

    /** 처리할 대기 (공간 · 물품): 일반 예약 · 대기 · 마감 전 */
    private ReservationStore.Row pending(ReservationStore.ClubRow club, UUID reservationId, Instant now) {
        ReservationStore.Row target = store.lockReservation(club, reservationId);
        ReservationView view = target.view();
        if (view.kind() != ReservationKind.RESERVATION) {
            throw new SceneException(ErrorCode.RESERVATION_NOT_FOUND);
        }
        if (!target.openPending(now)) {
            throw new SceneException(ErrorCode.RESERVATION_STATE_CHANGED);
        }
        return target;
    }

    /** 서울 기준 정시 칸 · 시작 < 끝 · 시작이 지금 뒤 */
    private static void checkSlot(Instant startsAt, Instant endsAt, Instant now) {
        if (!startsAt.isBefore(endsAt) || !SceneTime.onHour(startsAt) || !SceneTime.onHour(endsAt)) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        if (!startsAt.isAfter(now)) {
            throw new SceneException(ErrorCode.RESERVATION_IN_PAST);
        }
    }
}
