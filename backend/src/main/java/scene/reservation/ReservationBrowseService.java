package scene.reservation;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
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

/** 연습 공간 예약을 찾아보는 읽기: 내 예약의 탭 · 최근 처리 · 오늘 전체 · 가까운 빈 시간 · 최근 함께한 부원 (FN-3) */
@Service
public class ReservationBrowseService {

    /** 지난 예약 · 거절, 취소를 보이는 기간. 거절 사유를 지우는 기준과 같다 */
    static final Duration HISTORY = ReservationStore.REJECT_REASON_KEPT;
    static final Duration RECENT_DECISIONS = Duration.ofDays(7);
    static final int MAX_MINE = 100;
    static final int MAX_RECENT_DECISIONS = 20;
    static final int MAX_PARTNERS = 10;
    static final int MAX_OTHER_SPACES = 3;
    static final int SEARCH_DAYS = 7;

    /** 내가 담당자이거나 함께 쓰는 예약 */
    private static final String MINE = """
            (r.owner_user_id = :me OR EXISTS (SELECT 1 FROM reservation_participants p
                                              WHERE p.reservation_id = r.id AND p.user_id = :me))""";

    /** 내 다가오는 예약: 목록 · 홈 · 내 활동의 숫자가 이 조건 하나를 쓴다 */
    static final String UPCOMING_MINE = """
            s.deleted_at IS NULL
              AND ((r.status = 'CONFIRMED' AND r.ends_at > :now) OR (r.status = 'PENDING' AND r.starts_at > :now))
              AND\s""" + MINE;

    private final ReservationStore store;
    private final JdbcClient jdbc;
    private final Clock clock;

    ReservationBrowseService(ReservationStore store, JdbcClient jdbc, Clock clock) {
        this.store = store;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * 내 예약. 다가오는 것은 시작 순, 지난 것(끝난 확정)은 늦게 끝난 순, 거절 · 취소는 늦게 처리한 순.
     * 정기 예약의 시각을 바꿔 새로 만든 앞 회차는 뺀다 (취소가 아니라 옮긴 것). 거절 사유는 전달한 것만
     */
    @RequiresClubMember
    @Transactional(readOnly = true)
    public ReservationBrowse.ReservationRecords mine(UUID clubId, long userId, ReservationBrowse.MineType type) {
        Instant now = clock.instant();
        String where = switch (type) {
            case UPCOMING -> UPCOMING_MINE + " ORDER BY r.starts_at, r.id";
            case PAST -> "r.status = 'CONFIRMED' AND r.ends_at <= :now AND r.ends_at > :since AND " + MINE
                    + " ORDER BY r.ends_at DESC, r.id DESC";
            case ENDED -> "r.status IN ('REJECTED', 'CANCELED') AND r.end_reason <> 'RECURRENCE_CHANGED' "
                    + "AND r.decided_at > :since AND " + MINE + " ORDER BY r.decided_at DESC, r.id DESC";
        };
        return records(clubId, userId, where, Map.of("me", userId, "now", ReservationStore.utc(now),
                "since", ReservationStore.utc(now.minus(HISTORY))), MAX_MINE, false, now);
    }

    /**
     * 최근 7일에 사람이 승인하거나 거절한 것. 바로 확정 · 대리 예약 · 정기 회차는 신청한 시각과 확정한 시각이 같아 빠진다.
     * 전달하지 않은 거절 사유까지 실으므로 권한을 잡고 다시 본다 (행을 잡아서 읽기 전용 트랜잭션이 아니다)
     */
    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public ReservationBrowse.ReservationRecords recentDecisions(UUID clubId, long userId) {
        store.lockClub(clubId, userId, ClubPermission.RESERVATION_APPROVE);
        Instant now = clock.instant();
        return records(clubId, userId, """
                ((r.status = 'CONFIRMED' AND r.decided_at > r.created_at)
                  OR (r.status = 'REJECTED' AND r.end_reason = 'REJECTED_BY_APPROVER'))
                 AND r.decided_at > :since
                 ORDER BY r.decided_at DESC, r.id DESC""",
                Map.of("since", ReservationStore.utc(now.minus(RECENT_DECISIONS))), MAX_RECENT_DECISIONS, true, now);
    }

    private ReservationBrowse.ReservationRecords records(UUID clubId, long userId, String where,
            Map<String, ?> params, int limit, boolean approver, Instant now) {
        List<ReservationStore.Row> rows = jdbc.sql(ReservationStore.VIEW_SELECT + """
                         WHERE r.club_id = :club AND r.kind = 'RESERVATION' AND s.kind = 'SPACE' AND\s""" + where
                        + " LIMIT :limit")
                .param("club", store.findClub(clubId).id())
                .params(params)
                .param("limit", limit)
                .query((rs, n) -> ReservationStore.row(rs, userId).withRejectReason(approver, now))
                .list();
        record Space(String name, boolean deleted) {
        }
        Map<UUID, Space> spaces = new HashMap<>();
        jdbc.sql("SELECT public_id, name, deleted_at IS NOT NULL AS deleted FROM resources "
                        + "WHERE club_id = :club AND kind = 'SPACE'")
                .param("club", store.findClub(clubId).id())
                .query(rs -> {
                    spaces.put(rs.getObject("public_id", UUID.class),
                            new Space(rs.getString("name"), rs.getBoolean("deleted")));
                });
        List<ReservationView> views = store.views(rows);
        return new ReservationBrowse.ReservationRecords(IntStream.range(0, rows.size()).mapToObj(i -> {
            Space space = spaces.get(views.get(i).resourceId());
            return new ReservationBrowse.ReservationRecord(views.get(i), space.name(), space.deleted(),
                    rows.get(i).decidedAt());
        }).toList());
    }

    /** 내 활동의 숫자: 동아리(내부 번호)마다 다가오는 연습 공간 예약. 목록과 같이 {@link #MAX_MINE}까지 */
    @Transactional(readOnly = true)
    public Map<Long, Integer> upcomingCounts(long userId) {
        Map<Long, Integer> counts = new HashMap<>();
        jdbc.sql("""
                        SELECT r.club_id, least(count(*), :max) AS n FROM reservations r JOIN resources s ON s.id = r.resource_id
                        WHERE r.kind = 'RESERVATION' AND s.kind = 'SPACE' AND\s""" + UPCOMING_MINE
                        + " GROUP BY r.club_id")
                .param("max", MAX_MINE)
                .param("me", userId)
                .param("now", ReservationStore.utc(clock.instant()))
                .query(rs -> {
                    counts.put(rs.getLong("club_id"), rs.getInt("n"));
                });
        return counts;
    }

    @RequiresClubMember
    @Transactional(readOnly = true)
    public ReservationBrowse.TodayReservations today(UUID clubId) {
        LocalDate today = SceneTime.date(clock.instant());
        return new ReservationBrowse.TodayReservations(jdbc.sql(ReservationStore.VIEW_SELECT
                        .replace("SELECT r.id,", "SELECT s.name AS resource_name, r.id,") + """
                         WHERE r.club_id = :club AND r.kind = 'RESERVATION' AND s.kind = 'SPACE' AND s.deleted_at IS NULL
                           AND r.status = 'CONFIRMED' AND r.starts_at < :to AND r.ends_at > :from
                         ORDER BY r.starts_at, lower(s.name COLLATE "C"), r.id
                        """)
                .param("club", store.findClub(clubId).id())
                .param("from", ReservationStore.utc(SceneTime.startOf(today)))
                .param("to", ReservationStore.utc(SceneTime.startOf(today.plusDays(1))))
                .query((rs, n) -> new ReservationBrowse.TodayReservation(rs.getObject("public_id", UUID.class),
                        rs.getObject("resource_public_id", UUID.class), rs.getString("resource_name"),
                        ReservationStore.instant(rs, "starts_at"), ReservationStore.instant(rs, "ends_at"),
                        rs.getString("memo"), rs.getString("owner_nickname")))
                .list());
    }

    /**
     * 찬 시간 대신 권하는 시간: 같은 공간의 그날 뒤쪽 첫 빈 시간(없으면 7일 안 같은 시각의 첫 날) 하나,
     * 같은 시각에 빈 다른 공간 셋까지. 확정 · 차단 · 점검 · 승인 대기가 없고 공간의 규칙에 맞는 것만
     */
    @RequiresClubMember
    @Transactional(readOnly = true)
    public ReservationBrowse.FreeSlots freeSlots(UUID clubId, long userId, UUID resourceId, Instant startsAt,
            int hours) {
        Instant now = clock.instant();
        LocalDate today = SceneTime.date(now);
        if (!SceneTime.onHour(startsAt) || startsAt.isBefore(SceneTime.startOf(today))
                || startsAt.isAfter(SceneTime.startOf(today.plusDays(366)))) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        boolean approver = store.canApprove(store.findClub(clubId), userId);
        Duration length = Duration.ofHours(hours);
        ReservationStore.ResourceRow asked = store.findResource(clubId, resourceId);

        List<ReservationBrowse.FreeSlot> found = new ArrayList<>();
        LocalDate day = SceneTime.date(startsAt);
        List<Instant> candidates = new ArrayList<>();
        for (Instant t = startsAt.plus(Duration.ofHours(1)); SceneTime.date(t).equals(day);
                t = t.plus(Duration.ofHours(1))) {
            candidates.add(t);
        }
        for (int d = 1; d <= SEARCH_DAYS; d++) {
            candidates.add(startsAt.plus(Duration.ofDays(d)));
        }
        Instant until = startsAt.plus(Duration.ofDays(SEARCH_DAYS + 2));
        add(found, asked, firstFree(asked, candidates, length, until, approver, now), length);
        for (ReservationStore.ResourceRow other : store.resources(clubId)) {
            if (found.stream().filter(f -> !f.resourceId().equals(resourceId)).count() == MAX_OTHER_SPACES) {
                break;
            }
            if (other.id() != asked.id()) {
                add(found, other, firstFree(other, List.of(startsAt), length, until, approver, now), length);
            }
        }
        return new ReservationBrowse.FreeSlots(found);
    }

    private static void add(List<ReservationBrowse.FreeSlot> found, ReservationStore.ResourceRow resource,
            @Nullable Instant startsAt, Duration length) {
        if (startsAt != null) {
            found.add(new ReservationBrowse.FreeSlot(resource.publicId(), resource.name(), startsAt,
                    startsAt.plus(length)));
        }
    }

    private @Nullable Instant firstFree(ReservationStore.ResourceRow resource, List<Instant> candidates,
            Duration length, Instant until, boolean approver, Instant now) {
        if (!approver && resource.maxHours() != null && length.compareTo(Duration.ofHours(resource.maxHours())) > 0) {
            return null;
        }
        record Busy(Instant startsAt, Instant endsAt) {
        }
        List<Busy> busy = jdbc.sql("""
                        SELECT starts_at, ends_at FROM reservations
                        WHERE resource_id = :resource AND ends_at > :from AND starts_at < :until
                          AND (status = 'CONFIRMED' OR (status = 'PENDING' AND starts_at > :now))
                        """)
                .param("resource", resource.id())
                .param("from", ReservationStore.utc(candidates.getFirst()))
                .param("until", ReservationStore.utc(until))
                .param("now", ReservationStore.utc(now))
                .query((rs, n) -> new Busy(ReservationStore.instant(rs, "starts_at"),
                        ReservationStore.instant(rs, "ends_at")))
                .list();
        LocalDate lastDay = resource.bookableUntil(SceneTime.date(now));
        for (Instant start : candidates) {
            Instant end = start.plus(length);
            if (start.isAfter(now)
                    && (approver || !SceneTime.date(start).isAfter(lastDay) && resource.openDuring(start, end))
                    && busy.stream().noneMatch(b -> b.startsAt().isBefore(end) && b.endsAt().isAfter(start))) {
                return start;
            }
        }
        return null;
    }

    /** 최근 90일에 시작한 확정 예약에서 나와 같이 있던 활동 부원, 최근 순 10명 */
    @RequiresClubMember
    @Transactional(readOnly = true)
    public ReservationBrowse.RecentPartners recentPartners(UUID clubId, long userId) {
        Instant now = clock.instant();
        return new ReservationBrowse.RecentPartners(jdbc.sql("""
                        SELECT u.public_id
                        FROM reservations r
                        JOIN resources s ON s.id = r.resource_id AND s.kind = 'SPACE'
                        JOIN LATERAL (SELECT r.owner_user_id AS user_id
                                      UNION SELECT p.user_id FROM reservation_participants p
                                            WHERE p.reservation_id = r.id) who ON who.user_id <> :me
                        JOIN club_memberships m ON m.club_id = r.club_id AND m.user_id = who.user_id
                                               AND m.status = 'ACTIVE'
                        JOIN users u ON u.id = who.user_id AND u.status = 'ACTIVE'
                        WHERE r.club_id = :club AND r.kind = 'RESERVATION' AND r.status = 'CONFIRMED'
                          AND r.starts_at <= :now AND r.starts_at > :since AND\s""" + MINE + """

                        GROUP BY u.public_id, u.id ORDER BY max(r.starts_at) DESC, u.id LIMIT :limit
                        """)
                .param("club", store.findClub(clubId).id())
                .param("me", userId)
                .param("now", ReservationStore.utc(now))
                .param("since", ReservationStore.utc(now.minus(HISTORY)))
                .param("limit", MAX_PARTNERS)
                .query(UUID.class)
                .list());
    }
}
