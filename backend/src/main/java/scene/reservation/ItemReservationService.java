package scene.reservation;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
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

/**
 * 물품을 날짜로 빌리고 반납한다 (FN-4). 기간은 시작일 0시부터 반납일 다음 날 0시까지(서울)로 저장해
 * 연습 공간과 같은 배타 제약을 쓴다. 반납하면 {@code RETURNED}가 되어 같은 날 바로 다시 빌릴 수 있다.
 * 승인 · 거절 · 취소는 {@link ReservationService}의 것을 함께 쓴다.
 */
@Service
public class ItemReservationService {

    /** 시작일은 오늘부터 이만큼 뒤까지 */
    static final int MAX_DAYS_AHEAD = 30;
    /** 시작일과 반납일을 넣어 센 날수 */
    static final int MAX_LOAN_DAYS = 14;
    static final int MAX_LIST = 200;

    private static final String SELECT = """
            SELECT r.public_id, r.status, r.starts_at, r.ends_at, r.memo, r.end_reason, r.returned_at,
                   r.owner_user_id, u.public_id AS owner_public_id, COALESCE(m.nickname, u.nickname) AS owner_nickname,
                   s.public_id AS item_public_id, s.name AS item_name,
                   r.reject_reason, r.reject_reason_shared, r.decided_at, r.id,
                   CASE r.status WHEN 'PENDING' THEN r.starts_at + interval '1 day'
                                 WHEN 'RETURNED' THEN r.returned_at ELSE r.decided_at END AS ended_at
            FROM reservations r
            JOIN resources s ON s.id = r.resource_id AND s.kind = 'ITEM'
            JOIN users u ON u.id = r.owner_user_id
            LEFT JOIN club_memberships m ON m.club_id = r.club_id AND m.user_id = r.owner_user_id
            WHERE r.club_id = :club AND r.kind = 'RESERVATION'
            """;
    /** 끝나지 않은 것: 시작일이 안 끝난 대기 + 반납하지 않은 확정 */
    private static final String OPEN = " AND (r.status = 'CONFIRMED' OR (r.status = 'PENDING' AND r.starts_at > :openAfter))";

    private final ReservationStore store;
    private final JdbcClient jdbc;
    private final Clock clock;

    ItemReservationService(ReservationStore store, JdbcClient jdbc, Clock clock) {
        this.store = store;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @RequiresClubMember
    @Transactional(readOnly = true)
    public ItemList items(UUID clubId, long userId) {
        ReservationStore.ClubRow club = store.findClub(clubId);
        List<ItemView> items = items(club, null);
        return new ItemList(items, open(club, userId, false, " AND r.owner_user_id = :me", Map.of("me", userId)),
                (int) items.stream().filter(i -> i.current() == null).count());
    }

    @RequiresClubMember
    @Transactional
    public ItemDetail item(UUID clubId, long userId, UUID itemId) {
        ReservationStore.ClubRow club = store.lockClub(clubId);
        boolean approver = store.lockApprover(club, userId);
        ItemView item = items(club, itemId).stream().findFirst()
                .orElseThrow(() -> new SceneException(ErrorCode.ITEM_NOT_FOUND));
        return new ItemDetail(item, open(club, userId, approver, " AND s.public_id = :item", Map.of("item", itemId)));
    }

    @RequiresClubPermission(ClubPermission.RESERVATION_CREATE)
    @Transactional
    public ItemReservationView reserve(UUID clubId, long userId, UUID itemId, LocalDate startsOn, LocalDate returnsOn,
            @Nullable String memo) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId, userId, ClubPermission.RESERVATION_CREATE);
        ReservationStore.ResourceRow item = store.lockItem(club, itemId);

        LocalDate today = SceneTime.date(now);
        if (returnsOn.isBefore(startsOn)) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        if (startsOn.isBefore(today)) {
            throw new SceneException(ErrorCode.RESERVATION_IN_PAST);
        }
        if (startsOn.isAfter(today.plusDays(MAX_DAYS_AHEAD))) {
            throw new SceneException(ErrorCode.OUTSIDE_BOOKING_WINDOW);
        }
        if (!returnsOn.isBefore(startsOn.plusDays(MAX_LOAN_DAYS))) {
            throw new SceneException(ErrorCode.RESERVATION_TOO_LONG);
        }
        boolean approver = store.canApprove(club, userId);
        long id = store.place(club, item, userId, Set.of(), userId, approver,
                SceneTime.startOf(startsOn), SceneTime.startOf(returnsOn.plusDays(1)), memo, now);
        return one(club, userId, approver, " AND r.id = :id", id, now);
    }

    @RequiresClubMember
    @Transactional
    public ItemReservationView detail(UUID clubId, long userId, UUID reservationId) {
        ReservationStore.ClubRow club = store.lockClub(clubId);
        return one(club, userId, store.lockApprover(club, userId), " AND r.public_id = :id", reservationId, clock.instant());
    }

    /**
     * 반납. 빌린 사람 또는 예약 승인 권한자가 시작일부터 누른다. 이미 반납했으면 그대로 (처음 누른 사람 · 시각을 남긴다).
     * 예약 행을 잠그므로 취소 · 다른 반납과 겹쳐도 하나만 바뀐다
     */
    @RequiresClubMember
    @Transactional
    public ItemReservationView returnItem(UUID clubId, long userId, UUID reservationId) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId);
        boolean approver = store.lockApprover(club, userId);
        ReservationStore.Row target = store.lockReservation(club, reservationId);
        if (target.resourceKind() != ResourceKind.ITEM) {
            throw new SceneException(ErrorCode.RESERVATION_NOT_FOUND);
        }
        if (target.ownerUserIdOrZero() != userId && !approver) {
            throw new SceneException(ErrorCode.FORBIDDEN);
        }
        ReservationStatus status = target.view().status();
        if (status != ReservationStatus.RETURNED) {
            if (status != ReservationStatus.CONFIRMED || target.view().startsAt().isAfter(now)) {
                throw new SceneException(ErrorCode.RESERVATION_STATE_CHANGED);
            }
            jdbc.sql("""
                            UPDATE reservations
                            SET status = 'RETURNED', returned_at = :now, returned_by_user_id = :user, updated_at = :now
                            WHERE id = :id
                            """)
                    .param("now", ReservationStore.utc(now))
                    .param("user", userId)
                    .param("id", target.id())
                    .update();
        }
        return one(club, userId, approver, " AND r.id = :id", target.id(), now);
    }

    /** 승인 대기 · 대여 중 · 반납 늦음 (시작 전 확정은 뺀다) */
    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public ItemReservationList toHandle(UUID clubId, long userId) {
        return new ItemReservationList(open(store.lockClub(clubId, userId, ClubPermission.RESERVATION_APPROVE), userId, true,
                " AND (r.status = 'PENDING' OR r.starts_at <= :now)",
                Map.of("now", ReservationStore.utc(clock.instant()))));
    }

    /**
     * 내가 빌렸거나 신청한 것 가운데 90일 안에 끝난 것(반납 · 거절 · 취소), 늦게 끝난 순. 지운 물품도 남는다.
     * 일괄 처리 전이라도 시작일이 끝난 대기는 거절로 본다. 거절 사유는 전달한 것만
     */
    @RequiresClubMember
    @Transactional(readOnly = true)
    public ItemReservationList myEnded(UUID clubId, long userId) {
        Instant now = clock.instant();
        return new ItemReservationList(jdbc.sql("SELECT * FROM (" + SELECT + """
                         AND r.owner_user_id = :me
                         AND (r.status IN ('REJECTED', 'CANCELED', 'RETURNED')
                              OR (r.status = 'PENDING' AND r.starts_at <= :openAfter))
                        ) ended
                        WHERE ended_at > :since ORDER BY ended_at DESC, id DESC LIMIT :limit
                        """)
                .param("club", store.findClub(clubId).id())
                .param("me", userId)
                .param("openAfter", ReservationStore.utc(ResourceKind.ITEM.openAfter(now)))
                .param("since", ReservationStore.utc(now.minus(ReservationBrowseService.HISTORY)))
                .param("limit", MAX_LIST)
                .query((rs, n) -> view(rs, userId, false, now))
                .list());
    }

    /** 살아 있는 물품, 이름순. {@code itemId}가 있으면 그것만 */
    private List<ItemView> items(ReservationStore.ClubRow club, @Nullable UUID itemId) {
        Instant now = clock.instant();
        return jdbc.sql("""
                        SELECT s.public_id, s.name, s.notice, s.approval_mode, s.storage_place, s.pickup_place,
                               l.ends_at, l.owner_public_id, l.owner_nickname
                        FROM resources s
                        LEFT JOIN LATERAL (
                            SELECT r.ends_at, u.public_id AS owner_public_id,
                                   COALESCE(m.nickname, u.nickname) AS owner_nickname
                            FROM reservations r
                            JOIN users u ON u.id = r.owner_user_id
                            LEFT JOIN club_memberships m ON m.club_id = r.club_id AND m.user_id = r.owner_user_id
                            WHERE r.resource_id = s.id AND r.status = 'CONFIRMED' AND r.starts_at <= :now
                            ORDER BY r.starts_at, r.id LIMIT 1
                        ) l ON true
                        WHERE s.club_id = :club AND s.kind = 'ITEM' AND s.deleted_at IS NULL
                          AND (CAST(:item AS uuid) IS NULL OR s.public_id = :item)
                        ORDER BY lower(s.name COLLATE "C"), s.id
                        """)
                .param("club", club.id())
                .param("now", ReservationStore.utc(now))
                .param("item", itemId)
                .query((rs, n) -> {
                    Timestamp ends = rs.getTimestamp("ends_at");
                    return new ItemView(rs.getObject("public_id", UUID.class), rs.getString("name"),
                            rs.getString("notice"), ApprovalMode.valueOf(rs.getString("approval_mode")),
                            rs.getString("storage_place"), rs.getString("pickup_place"),
                            ends == null ? null : new ItemView.CurrentLoan(new ReservationView.ReservationOwner(
                                    rs.getObject("owner_public_id", UUID.class), rs.getString("owner_nickname")),
                                    lastDay(ends.toInstant()), !ends.toInstant().isAfter(now)));
                })
                .list();
    }

    private List<ItemReservationView> open(ReservationStore.ClubRow club, long viewerId, boolean approver, String where,
            Map<String, ?> params) {
        Instant now = clock.instant();
        return jdbc.sql(SELECT + OPEN + where + " ORDER BY r.starts_at, r.id LIMIT :limit")
                .param("club", club.id())
                .param("openAfter", ReservationStore.utc(ResourceKind.ITEM.openAfter(now)))
                .param("limit", MAX_LIST)
                .params(params)
                .query((rs, n) -> view(rs, viewerId, approver, now))
                .list();
    }

    private ItemReservationView one(ReservationStore.ClubRow club, long viewerId, boolean approver, String where,
            Object id, Instant now) {
        return jdbc.sql(SELECT + where)
                .param("club", club.id())
                .param("id", id)
                .query((rs, n) -> view(rs, viewerId, approver, now))
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.RESERVATION_NOT_FOUND));
    }

    private static ItemReservationView view(ResultSet rs, long viewerId, boolean approver, Instant now)
            throws SQLException {
        Instant startsAt = ReservationStore.instant(rs, "starts_at");
        Instant endsAt = ReservationStore.instant(rs, "ends_at");
        ReservationStatus status = ReservationStatus.valueOf(rs.getString("status"));
        ItemReservationView.LoanState state = ItemReservationView.LoanState.of(status, startsAt, endsAt, now);
        boolean mine = rs.getLong("owner_user_id") == viewerId;
        String reason = rs.getString("end_reason");
        boolean expired = status == ReservationStatus.PENDING && state != ItemReservationView.LoanState.PENDING;
        Timestamp returned = rs.getTimestamp("returned_at");
        Timestamp decided = rs.getTimestamp("decided_at");
        return new ItemReservationView(rs.getObject("public_id", UUID.class),
                rs.getObject("item_public_id", UUID.class), rs.getString("item_name"), state,
                SceneTime.date(startsAt), lastDay(endsAt), mine || approver ? rs.getString("memo") : null,
                new ReservationView.ReservationOwner(rs.getObject("owner_public_id", UUID.class),
                        rs.getString("owner_nickname")),
                expired ? EndReason.EXPIRED : reason == null ? null : EndReason.valueOf(reason),
                returned == null ? null : returned.toInstant(), mine,
                ReservationStore.visibleRejectReason(rs.getString("reject_reason"),
                        rs.getBoolean("reject_reason_shared"), decided == null ? null : decided.toInstant(), mine,
                        approver, now));
    }

    /** 끝은 반납일 다음 날 0시라 하루를 뺀다 */
    private static LocalDate lastDay(Instant endsAt) {
        return SceneTime.date(endsAt).minusDays(1);
    }
}
