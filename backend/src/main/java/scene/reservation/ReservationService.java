package scene.reservation;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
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

    private final ReservationStore store;
    private final JdbcClient jdbc;
    private final Clock clock;

    ReservationService(ReservationStore store, JdbcClient jdbc, Clock clock) {
        this.store = store;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** 예약 신청. {@code ownerId}가 다른 사람이면 대리 예약 */
    public record NewReservation(UUID resourceId, Instant startsAt, Instant endsAt, @Nullable String memo,
            @Nullable UUID ownerId) {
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
        return new Timetable(jdbc.sql(ReservationStore.VIEW_SELECT + """
                         WHERE r.resource_id = :resource
                           AND (r.status = 'CONFIRMED' OR (r.status = 'PENDING' AND r.starts_at > :now))
                           AND r.starts_at < :to AND r.ends_at > :from
                         ORDER BY r.starts_at, r.id
                        """)
                .param("resource", resource.id())
                .param("now", ReservationStore.utc(now))
                .param("from", ReservationStore.utc(SceneTime.startOf(from)))
                .param("to", ReservationStore.utc(SceneTime.startOf(to.plusDays(1))))
                .query((rs, n) -> ReservationStore.row(rs, userId).view())
                .list());
    }

    @RequiresClubPermission(ClubPermission.RESERVATION_CREATE)
    @Transactional
    public ReservationView create(UUID clubId, long userId, NewReservation input) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId);
        ReservationStore.ResourceRow resource = store.lockResource(club, input.resourceId());
        boolean approver = store.canApprove(club, userId);

        long ownerId = userId;
        if (input.ownerId() != null) {
            if (!approver) {
                throw new SceneException(ErrorCode.FORBIDDEN);
            }
            ownerId = store.activeMember(club, input.ownerId())
                    .orElseThrow(() -> new SceneException(ErrorCode.MEMBER_NOT_FOUND));
        }

        checkSlot(input.startsAt(), input.endsAt(), now);
        Duration length = Duration.between(input.startsAt(), input.endsAt());
        if (length.compareTo(MAX_RESERVATION) > 0) {
            throw new SceneException(ErrorCode.RESERVATION_TOO_LONG);
        }
        if (!approver) {
            if (resource.maxHours() != null && length.compareTo(Duration.ofHours(resource.maxHours())) > 0) {
                throw new SceneException(ErrorCode.RESERVATION_TOO_LONG);
            }
            if (SceneTime.date(input.startsAt()).isAfter(SceneTime.date(now).plusDays(resource.bookingWindowDays()))) {
                throw new SceneException(ErrorCode.OUTSIDE_BOOKING_WINDOW);
            }
        }

        if (!store.confirmedOverlaps(resource.id(), input.startsAt(), input.endsAt(), userId).isEmpty()) {
            throw new SceneException(ErrorCode.RESERVATION_CONFLICT);
        }
        boolean confirm = approver || resource.approvalMode() == ApprovalMode.AUTO;
        if (!confirm && store.ownerHasOverlappingPending(resource.id(), ownerId, input.startsAt(), input.endsAt())) {
            throw new SceneException(ErrorCode.RESERVATION_DUPLICATE_PENDING);
        }

        long id = store.insert(club, resource.id(), ReservationKind.RESERVATION,
                confirm ? ReservationStatus.CONFIRMED : ReservationStatus.PENDING, ownerId, userId,
                input.startsAt(), input.endsAt(), input.memo(), now);

        if (confirm) {
            store.notifyOwners(store.rejectOverlappingPending(resource.id(), input.startsAt(), input.endsAt(), id,
                    userId, now), NotificationType.RESERVATION_REJECTED, userId, now);
            if (approver) {
                if (ownerId != userId) {
                    store.notify(List.of(ownerId), NotificationType.RESERVATION_CONFIRMED, id, ownerId, userId, now);
                }
            } else {
                store.notify(others(store.approvers(club), userId), NotificationType.RESERVATION_AUTO_CONFIRMED, id,
                        ownerId, userId, now);
            }
        } else {
            store.notify(others(store.approvers(club), userId), NotificationType.RESERVATION_REQUESTED, id, ownerId,
                    userId, now);
        }
        return store.view(id, userId);
    }

    /** 대기 → 확정. 겹치는 다른 대기는 같은 트랜잭션에서 거절된다 */
    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public ReservationView approve(UUID clubId, long userId, UUID reservationId) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId);
        ReservationStore.ResourceRow resource = store.lockResource(club, store.resourceIdOf(club, reservationId));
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

    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public ReservationView reject(UUID clubId, long userId, UUID reservationId) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId);
        ReservationStore.Row target = pending(club, reservationId, now);
        store.decide(target.id(), ReservationStatus.REJECTED, EndReason.REJECTED_BY_APPROVER, userId, now);
        store.notify(List.of(target.ownerUserIdOrZero()), NotificationType.RESERVATION_REJECTED, target.id(),
                target.ownerUserId(), userId, now);
        return store.view(target.id(), userId);
    }

    /** 담당자 본인 또는 예약 승인 권한자가 시작 전 대기 · 확정을 취소한다. 차단 시간은 차단 API로만 */
    @RequiresClubMember
    @Transactional
    public ReservationView cancel(UUID clubId, long userId, UUID reservationId) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId);
        ReservationStore.Row target = store.lockReservation(club, reservationId);
        ReservationView view = target.view();
        if (view.kind() != ReservationKind.RESERVATION) {
            throw new SceneException(ErrorCode.RESERVATION_NOT_FOUND);
        }
        boolean own = target.ownerUserIdOrZero() == userId;
        if (!own && !store.canApprove(club, userId)) {
            throw new SceneException(ErrorCode.FORBIDDEN);
        }
        if (view.status() != ReservationStatus.PENDING && view.status() != ReservationStatus.CONFIRMED
                || !view.startsAt().isAfter(now)) {
            throw new SceneException(ErrorCode.RESERVATION_STATE_CHANGED);
        }
        store.decide(target.id(), ReservationStatus.CANCELED,
                own ? EndReason.CANCELED_BY_OWNER : EndReason.CANCELED_BY_APPROVER, userId, now);
        if (!own) {
            store.notify(List.of(target.ownerUserIdOrZero()), NotificationType.RESERVATION_CANCELED, target.id(),
                    target.ownerUserId(), userId, now);
        }
        return store.view(target.id(), userId);
    }

    /**
     * 차단 시간. 겹치는 확정 예약이 있는데 확인한 목록({@code cancelReservationIds})에 없는 것이 있으면
     * 409 {@code BLOCK_OVERLAPS} + 겹치는 예약 목록. 모두 확인했으면 그 예약을 취소 · 겹치는 대기를 거절한 뒤 넣는다
     */
    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public ReservationView block(UUID clubId, long userId, UUID resourceId, NewBlock input) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId);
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
        Set<UUID> current = new HashSet<>();
        overlaps.forEach(r -> current.add(r.view().reservationId()));
        if (!input.cancelReservationIds().containsAll(current)) {
            throw new SceneException(ErrorCode.BLOCK_OVERLAPS,
                    Map.of("reservations", overlaps.stream().map(ReservationStore.Row::view).toList()));
        }

        // 취소 · 거절을 넣기 전에 보낸다 (넣을 때 배타 제약이 검사한다)
        store.notifyOwners(store.cancelOverlappingConfirmed(resource.id(), input.startsAt(), input.endsAt(),
                EndReason.BLOCKED, userId, now), NotificationType.RESERVATION_CANCELED, userId, now);
        store.notifyOwners(store.rejectOverlappingPending(resource.id(), input.startsAt(), input.endsAt(), 0L,
                userId, now), NotificationType.RESERVATION_REJECTED, userId, now);
        long id = store.insert(club, resource.id(), ReservationKind.BLOCK, ReservationStatus.CONFIRMED, null, userId,
                input.startsAt(), input.endsAt(), input.memo(), now);
        return store.view(id, userId);
    }

    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public void unblock(UUID clubId, long userId, UUID resourceId, UUID reservationId) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId);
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

    /** 처리할 대기: 일반 예약 · 대기 · 시작 전 (일괄 처리 전에도 시작이 지났으면 끝난 것으로 본다) */
    private ReservationStore.Row pending(ReservationStore.ClubRow club, UUID reservationId, Instant now) {
        ReservationStore.Row target = store.lockReservation(club, reservationId);
        ReservationView view = target.view();
        if (view.kind() != ReservationKind.RESERVATION) {
            throw new SceneException(ErrorCode.RESERVATION_NOT_FOUND);
        }
        if (view.status() != ReservationStatus.PENDING || !view.startsAt().isAfter(now)) {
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

    private static List<Long> others(List<Long> users, long except) {
        return users.stream().filter(u -> u != except).toList();
    }
}
