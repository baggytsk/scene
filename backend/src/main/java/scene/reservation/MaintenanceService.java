package scene.reservation;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.club.ClubPermission;
import scene.club.RequiresClubPermission;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.time.SceneTime;

/**
 * 공간의 점검과 차단 목록 (FN-3). 점검은 {@code maintenance} 표시를 단 차단 한 줄이라, 겹침 제약 · 시간표 ·
 * 정기 예약 충돌이 차단과 똑같이 막는다. 한 공간에 하나이고, 켜기 · 고치기 · 풀기는 공간 행을 잠근다
 */
@Service
public class MaintenanceService {

    private static final String CURRENT = """
             FROM reservations
            WHERE resource_id = :resource AND kind = 'BLOCK' AND maintenance AND status = 'CONFIRMED' AND ends_at > :now
            ORDER BY starts_at LIMIT 1
            """;

    private final ReservationStore store;
    private final JdbcClient jdbc;
    private final Clock clock;

    MaintenanceService(ReservationStore store, JdbcClient jdbc, Clock clock) {
        this.store = store;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    private record Active(long id, Instant startsAt) {
    }

    /** 지금 켜 둔 점검 */
    ResourceView.@Nullable Maintenance current(long resourceId) {
        return jdbc.sql("SELECT memo, starts_at, ends_at" + CURRENT)
                .param("resource", resourceId)
                .param("now", ReservationStore.utc(clock.instant()))
                .query((rs, n) -> new ResourceView.Maintenance(rs.getString("memo"),
                        ReservationStore.instant(rs, "starts_at"),
                        SceneTime.date(ReservationStore.instant(rs, "ends_at")).minusDays(1)))
                .optional()
                .orElse(null);
    }

    /**
     * 점검을 켜거나, 이미 켜 두었으면 까닭과 끝나는 날을 바꾼다. 켜면 다음 정시부터 {@code endsOn}(서울) 24시까지.
     * 바꿀 때는 같은 줄의 끝만 옮겨 점검이 끊기지 않는다. 확정 예약과 겹치면 차단과 같은 409 {@code BLOCK_OVERLAPS},
     * 차단한 시간과 겹치면 409 {@code MAINTENANCE_OVERLAPS_BLOCK}
     */
    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public void put(UUID clubId, long userId, UUID resourceId, String reason, LocalDate endsOn,
            Set<UUID> cancelReservationIds) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId, userId, ClubPermission.RESERVATION_APPROVE);
        ReservationStore.ResourceRow resource = store.lockResource(club, resourceId);
        Active active = active(resource, now);
        Instant startsAt = active != null ? active.startsAt()
                : now.truncatedTo(ChronoUnit.HOURS).plus(Duration.ofHours(1));
        if (endsOn.isBefore(SceneTime.date(now)) || endsOn.isAfter(SceneTime.date(startsAt).plusDays(366))) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        Instant endsAt = SceneTime.startOf(endsOn.plusDays(1));
        if (!startsAt.isBefore(endsAt)
                || Duration.between(startsAt, endsAt).compareTo(ReservationService.MAX_BLOCK) > 0) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }

        List<ReservationStore.Row> overlaps = store.confirmedOverlaps(resource.id(), startsAt, endsAt, userId)
                .stream().filter(r -> active == null || r.id() != active.id()).toList();
        if (overlaps.stream().anyMatch(r -> r.view().kind() == ReservationKind.BLOCK)) {
            throw new SceneException(ErrorCode.MAINTENANCE_OVERLAPS_BLOCK);
        }
        store.clearForBlock(resource, startsAt, endsAt, overlaps, cancelReservationIds, userId, now);
        if (active == null) {
            long id = store.insert(club, resource.id(), ReservationKind.BLOCK, ReservationStatus.CONFIRMED, null,
                    userId, startsAt, endsAt, reason, now);
            jdbc.sql("UPDATE reservations SET maintenance = true WHERE id = :id").param("id", id).update();
            return;
        }
        jdbc.sql("UPDATE reservations SET memo = :reason, ends_at = :endsAt, updated_at = :now WHERE id = :id")
                .param("reason", reason)
                .param("endsAt", ReservationStore.utc(endsAt))
                .param("now", ReservationStore.utc(now))
                .param("id", active.id())
                .update();
    }

    /** 점검을 푼다. 켜 둔 것이 없으면 그대로. 취소된 예약은 돌아오지 않는다 */
    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public void end(UUID clubId, long userId, UUID resourceId) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId, userId, ClubPermission.RESERVATION_APPROVE);
        ReservationStore.ResourceRow resource = store.lockResource(club, resourceId);
        Active active = active(resource, now);
        if (active != null) {
            store.decide(active.id(), ReservationStatus.CANCELED, EndReason.CANCELED_BY_APPROVER, userId, now);
        }
    }

    /** 끝나지 않은 차단, 시작 순. 점검은 {@link ResourceView#maintenance()}로 따로 보인다 */
    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public ReservationList blocks(UUID clubId, long userId, UUID resourceId) {
        store.lockClub(clubId, userId, ClubPermission.RESERVATION_APPROVE);
        return new ReservationList(store.views(jdbc.sql(ReservationStore.VIEW_SELECT + """
                         WHERE r.resource_id = :resource AND r.kind = 'BLOCK' AND NOT r.maintenance
                           AND r.status = 'CONFIRMED' AND r.ends_at > :now
                         ORDER BY r.starts_at, r.id
                         LIMIT :limit
                        """)
                .param("resource", store.findResource(clubId, resourceId).id())
                .param("now", ReservationStore.utc(clock.instant()))
                .param("limit", ReservationService.MAX_PENDING_LIST)
                .query((rs, n) -> ReservationStore.row(rs, userId))
                .list()));
    }

    /** 부르는 쪽이 공간 행을 잠갔다. 끝난 점검도 확정으로 남으므로 끝나지 않은 것만 본다 */
    private @Nullable Active active(ReservationStore.ResourceRow resource, Instant now) {
        return jdbc.sql("SELECT id, starts_at" + CURRENT + " FOR UPDATE")
                .param("resource", resource.id())
                .param("now", ReservationStore.utc(now))
                .query((rs, n) -> new Active(rs.getLong("id"), ReservationStore.instant(rs, "starts_at")))
                .optional()
                .orElse(null);
    }
}
