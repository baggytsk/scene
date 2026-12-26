package scene.reservation;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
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
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;

/**
 * 정기 예약 (FN-13). 매주 같은 요일 · 시각의 회차를 확정 예약으로 펼쳐 넣는다.
 * 확정 예약 · 차단과 겹치는 회차는 확인을 받고 건너뛴다. 바꾸기는 시작 전 회차에만 적용한다.
 * 쓰기 순서는 동아리 → 멤버십 → 공간 → 규칙 → 회차 (규칙 행을 회차보다 먼저 쓴다).
 */
@Service
public class RecurringReservationService {

    static final int MAX_MONTHS = 6;

    private final ReservationStore store;
    private final JdbcClient jdbc;
    private final NotificationWriter notifications;
    private final Clock clock;

    RecurringReservationService(ReservationStore store, JdbcClient jdbc, NotificationWriter notifications,
            Clock clock) {
        this.store = store;
        this.jdbc = jdbc;
        this.notifications = notifications;
        this.clock = clock;
    }

    /** 요일(1 월 ~ 7 일) · 서울 시각(시작 0~23, 끝 1~24) */
    public record Schedule(int weekday, int startHour, int endHour) {
    }

    public record NewRecurrence(UUID resourceId, String name, Schedule schedule, LocalDate startsOn,
            LocalDate endsOn, @Nullable UUID ownerId, Set<LocalDate> skipDates) {
    }

    public record RecurrenceUpdate(String name, Schedule schedule, LocalDate endsOn, UUID ownerId,
            Set<LocalDate> skipDates) {
    }

    /** 409 {@code RECURRENCE_OVERLAPS}의 회차 하나 */
    public record OverlappingOccurrence(LocalDate date, List<ReservationView> reservations) {
    }

    private record Slot(LocalDate date, Instant startsAt, Instant endsAt) {
    }

    private record Rule(long id, UUID publicId, long resourceId, UUID resourcePublicId, long ownerUserId,
            String name, Schedule schedule, LocalDate startsOn, LocalDate endsOn, boolean canceled) {
    }

    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional(readOnly = true)
    public RecurringReservationList list(UUID clubId, long userId) {
        return new RecurringReservationList(jdbc.sql(VIEW_SELECT + """
                         WHERE c.public_id = :club AND rr.canceled_at IS NULL AND rr.ends_on >= :today
                           AND s.deleted_at IS NULL
                         ORDER BY lower(s.name COLLATE "C"), s.id, rr.weekday, rr.start_hour, rr.id
                        """)
                .param("club", clubId)
                .param("today", SceneTime.date(clock.instant()))
                .query((rs, n) -> view(rs, List.of()))
                .list());
    }

    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public RecurringReservationView create(UUID clubId, long userId, NewRecurrence input) {
        Instant now = clock.instant();
        LocalDate today = SceneTime.date(now);
        ReservationStore.ClubRow club = store.lockClub(clubId);
        long ownerId = input.ownerId() == null ? userId
                : store.userIds(Set.of(input.ownerId())).get(input.ownerId());
        store.lockActiveMembers(club, List.of(userId, ownerId));
        store.recheck(club, userId, ClubPermission.RESERVATION_APPROVE);
        ReservationStore.ResourceRow resource = store.lockResource(club, input.resourceId());

        checkSchedule(input.schedule());
        if (input.startsOn().isBefore(today) || input.endsOn().isBefore(input.startsOn())
                || input.endsOn().isAfter(input.startsOn().plusMonths(MAX_MONTHS))) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        List<Slot> slots = slots(input.schedule(), input.startsOn(), input.endsOn(), now);
        Map<LocalDate, List<ReservationStore.Row>> overlaps = overlaps(resource.id(), slots, null, userId, now);
        checkConfirmed(overlaps, input.skipDates());
        if (slots.size() == overlaps.size()) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }

        long id = jdbc.sql("""
                        INSERT INTO recurring_reservations (club_id, resource_id, owner_user_id, created_by_user_id,
                                                            name, weekday, start_hour, end_hour, starts_on, ends_on,
                                                            created_at, updated_at)
                        VALUES (:club, :resource, :owner, :createdBy, :name, :weekday, :startHour, :endHour,
                                :startsOn, :endsOn, :now, :now)
                        RETURNING id
                        """)
                .param("club", club.id())
                .param("resource", resource.id())
                .param("owner", ownerId)
                .param("createdBy", userId)
                .param("name", input.name())
                .param("weekday", input.schedule().weekday())
                .param("startHour", input.schedule().startHour())
                .param("endHour", input.schedule().endHour())
                .param("startsOn", input.startsOn())
                .param("endsOn", input.endsOn())
                .param("now", ReservationStore.utc(now))
                .query(Long.class)
                .single();
        insertOccurrences(club, resource.id(), id, ownerId, input.name(), slots, overlaps, userId, now);
        if (ownerId != userId) {
            notify(List.of(ownerId), NotificationType.RECURRING_RESERVATION_ASSIGNED, id, ownerId, userId, now);
        }
        return view(id, List.copyOf(overlaps.keySet()));
    }

    /** '이후 회차 전체' 바꾸기. 요일 · 시각이 같으면 이름 · 담당자 · 끝일만, 바뀌면 시작 전 회차를 다시 펼친다 */
    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public RecurringReservationView update(UUID clubId, long userId, UUID recurrenceId, RecurrenceUpdate input) {
        Instant now = clock.instant();
        LocalDate today = SceneTime.date(now);
        ReservationStore.ClubRow club = store.lockClub(clubId);
        // 잠그지 않고 읽어 잠글 멤버십 · 공간을 정한다. 나가기(멤버십 → 규칙)와 순서를 맞춘다
        Rule peek = rule(club, recurrenceId, false);
        long newOwner = store.userIds(Set.of(input.ownerId())).get(input.ownerId());
        lockMemberships(club, new TreeSet<>(List.of(userId, peek.ownerUserId(), newOwner)));
        store.recheck(club, userId, ClubPermission.RESERVATION_APPROVE);
        store.lockActiveMembers(club, Set.of(newOwner));
        ReservationStore.ResourceRow resource = store.lockResource(club, peek.resourcePublicId());
        Rule rule = rule(club, recurrenceId, true);
        if (rule.canceled() || rule.ownerUserId() != peek.ownerUserId() || rule.endsOn().isBefore(today)) {
            throw new SceneException(ErrorCode.RESERVATION_STATE_CHANGED);
        }

        checkSchedule(input.schedule());
        if (input.endsOn().isBefore(rule.startsOn()) || input.endsOn().isBefore(today)
                || input.endsOn().isAfter(rule.startsOn().plusMonths(MAX_MONTHS))) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        boolean reschedule = !input.schedule().equals(rule.schedule());
        List<Slot> slots;
        if (reschedule) {
            LocalDate from = rule.startsOn().isAfter(today) ? rule.startsOn() : today;
            boolean startedToday = jdbc.sql("""
                            SELECT EXISTS (SELECT 1 FROM reservations
                                           WHERE recurrence_id = :id AND status = 'CONFIRMED'
                                             AND starts_at >= :dayStart AND starts_at <= :now)
                            """)
                    .param("id", rule.id())
                    .param("dayStart", ReservationStore.utc(SceneTime.startOf(today)))
                    .param("now", ReservationStore.utc(now))
                    .query(Boolean.class)
                    .single();
            slots = slots(input.schedule(), from, input.endsOn(), now).stream()
                    .filter(s -> !(startedToday && s.date().equals(today)))
                    .toList();
        } else if (input.endsOn().isAfter(rule.endsOn())) {
            slots = slots(input.schedule(), rule.endsOn().plusDays(1), input.endsOn(), now);
        } else {
            slots = List.of();
        }
        Map<LocalDate, List<ReservationStore.Row>> overlaps = overlaps(resource.id(), slots, rule.id(), userId, now);
        checkConfirmed(overlaps, input.skipDates());

        boolean ownerChanged = newOwner != rule.ownerUserId();
        boolean changed = reschedule || !input.endsOn().equals(rule.endsOn());
        if (!changed && !ownerChanged && input.name().equals(rule.name())) {
            return view(rule.id(), List.of());
        }
        jdbc.sql("""
                        UPDATE recurring_reservations
                        SET name = :name, weekday = :weekday, start_hour = :startHour, end_hour = :endHour,
                            ends_on = :endsOn, owner_user_id = :owner, updated_at = :now
                        WHERE id = :id
                        """)
                .param("name", input.name())
                .param("weekday", input.schedule().weekday())
                .param("startHour", input.schedule().startHour())
                .param("endHour", input.schedule().endHour())
                .param("endsOn", input.endsOn())
                .param("owner", newOwner)
                .param("now", ReservationStore.utc(now))
                .param("id", rule.id())
                .update();
        // 없어지는 회차를 먼저 취소한다 (넣을 때 배타 제약이 검사한다)
        Instant cancelFrom = reschedule ? now : SceneTime.startOf(input.endsOn().plusDays(1));
        cancelOccurrences(rule.id(), cancelFrom, EndReason.RECURRENCE_CHANGED, userId, now);
        insertOccurrences(club, resource.id(), rule.id(), newOwner, input.name(), slots, overlaps, userId, now);
        // 남은 회차: 이름은 모두, 담당자는 옛 규칙 담당자였던 회차만 (회차 하나만 바꾼 담당자는 그대로)
        jdbc.sql("""
                        UPDATE reservations
                        SET memo = :name,
                            owner_user_id = CASE WHEN owner_user_id = :oldOwner THEN :newOwner ELSE owner_user_id END,
                            updated_at = :now
                        WHERE recurrence_id = :id AND status IN ('PENDING', 'CONFIRMED') AND starts_at > :now
                        """)
                .param("name", input.name())
                .param("oldOwner", rule.ownerUserId())
                .param("newOwner", newOwner)
                .param("now", ReservationStore.utc(now))
                .param("id", rule.id())
                .update();

        if (ownerChanged) {
            notify(List.of(newOwner), NotificationType.RECURRING_RESERVATION_ASSIGNED, rule.id(), newOwner, userId,
                    now);
        } else if (changed) {
            notify(List.of(newOwner), NotificationType.RECURRING_RESERVATION_CHANGED, rule.id(), newOwner, userId,
                    now);
        }
        return view(rule.id(), List.copyOf(overlaps.keySet()));
    }

    /** 남은 회차 취소 */
    @RequiresClubPermission(ClubPermission.RESERVATION_APPROVE)
    @Transactional
    public void cancel(UUID clubId, long userId, UUID recurrenceId) {
        Instant now = clock.instant();
        ReservationStore.ClubRow club = store.lockClub(clubId, userId, ClubPermission.RESERVATION_APPROVE);
        Rule rule = rule(club, recurrenceId, true);
        if (rule.canceled()) {
            throw new SceneException(ErrorCode.RESERVATION_STATE_CHANGED);
        }
        jdbc.sql("UPDATE recurring_reservations SET canceled_at = :now, updated_at = :now WHERE id = :id")
                .param("now", ReservationStore.utc(now))
                .param("id", rule.id())
                .update();
        cancelOccurrences(rule.id(), now, EndReason.CANCELED_BY_APPROVER, userId, now);
        notify(List.of(rule.ownerUserId()), NotificationType.RECURRING_RESERVATION_CANCELED, rule.id(),
                rule.ownerUserId(), userId, now);
    }

    // ── 회차 ──

    /** {@code from} ~ {@code to}(서울 날짜) 사이 그 요일 칸, 시작이 지금 뒤인 것만 */
    private static List<Slot> slots(Schedule schedule, LocalDate from, LocalDate to, Instant now) {
        List<Slot> slots = new ArrayList<>();
        for (LocalDate d = from.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(schedule.weekday())));
                !d.isAfter(to); d = d.plusWeeks(1)) {
            Instant startsAt = d.atTime(schedule.startHour(), 0).atZone(SceneTime.ZONE).toInstant();
            // 24시는 다음 날 0시
            Instant endsAt = schedule.endHour() == 24 ? SceneTime.startOf(d.plusDays(1))
                    : d.atTime(schedule.endHour(), 0).atZone(SceneTime.ZONE).toInstant();
            if (startsAt.isAfter(now)) {
                slots.add(new Slot(d, startsAt, endsAt));
            }
        }
        return slots;
    }

    /** 칸마다 겹치는 확정. {@code except}가 있으면 이번에 취소할 그 규칙의 시작 전 회차는 뺀다 */
    private Map<LocalDate, List<ReservationStore.Row>> overlaps(long resourceId, List<Slot> slots,
            @Nullable Long except, long viewerId, Instant now) {
        Map<LocalDate, List<ReservationStore.Row>> result = new TreeMap<>();
        for (Slot slot : slots) {
            List<ReservationStore.Row> rows = jdbc.sql(ReservationStore.VIEW_SELECT + """
                             WHERE r.resource_id = :resource AND r.status = 'CONFIRMED'
                               AND tstzrange(r.starts_at, r.ends_at, '[)')
                                   && tstzrange(CAST(:startsAt AS timestamptz), CAST(:endsAt AS timestamptz), '[)')
                               AND (r.recurrence_id IS DISTINCT FROM COALESCE(CAST(:except AS bigint), 0) OR r.starts_at <= :now)
                             ORDER BY r.starts_at, r.id
                            """)
                    .param("resource", resourceId)
                    .param("startsAt", ReservationStore.utc(slot.startsAt()))
                    .param("endsAt", ReservationStore.utc(slot.endsAt()))
                    .param("except", except)
                    .param("now", ReservationStore.utc(now))
                    .query((rs, n) -> ReservationStore.row(rs, viewerId))
                    .list();
            if (!rows.isEmpty()) {
                result.put(slot.date(), rows);
            }
        }
        return result;
    }

    /** 확인한 날짜({@code skipDates})에 지금 겹치는 날짜가 모두 들어 있어야 한다 */
    private void checkConfirmed(Map<LocalDate, List<ReservationStore.Row>> overlaps, Set<LocalDate> skipDates) {
        if (!skipDates.containsAll(overlaps.keySet())) {
            List<OverlappingOccurrence> occurrences = overlaps.entrySet().stream()
                    .map(e -> new OverlappingOccurrence(e.getKey(), store.views(e.getValue())))
                    .toList();
            throw new SceneException(ErrorCode.RECURRENCE_OVERLAPS, Map.of("occurrences", occurrences));
        }
    }

    /** 겹친 날은 빼고 확정 회차를 넣고, 회차마다 겹치는 대기는 거절한다 */
    private void insertOccurrences(ReservationStore.ClubRow club, long resourceId, long recurrenceId, long ownerId,
            String name, List<Slot> slots, Map<LocalDate, ?> skipped, long userId, Instant now) {
        for (Slot slot : slots) {
            if (skipped.containsKey(slot.date())) {
                continue;
            }
            long id = store.insert(club, resourceId, ReservationKind.RESERVATION, ReservationStatus.CONFIRMED,
                    ownerId, userId, slot.startsAt(), slot.endsAt(), name, recurrenceId, now);
            store.notifyOwners(store.rejectOverlappingPending(resourceId, slot.startsAt(), slot.endsAt(), id, userId,
                    now), NotificationType.RESERVATION_REJECTED, userId, now);
        }
    }

    /** 그 규칙의 {@code from} 이후 시작하는 회차(시작 전만)를 취소한다. 회차마다 알림은 보내지 않는다 */
    private void cancelOccurrences(long recurrenceId, Instant from, EndReason reason, long actorId, Instant now) {
        jdbc.sql("""
                        UPDATE reservations
                        SET status = 'CANCELED', end_reason = :reason, decided_by_user_id = :actor,
                            decided_at = :now, updated_at = :now
                        WHERE recurrence_id = :id AND status IN ('PENDING', 'CONFIRMED')
                          AND starts_at > :now AND starts_at >= :from
                        """)
                .param("reason", reason.name())
                .param("actor", actorId)
                .param("now", ReservationStore.utc(now))
                .param("from", ReservationStore.utc(from))
                .param("id", recurrenceId)
                .update();
    }

    // ── 읽기 · 잠금 ──

    private Rule rule(ReservationStore.ClubRow club, UUID recurrenceId, boolean lock) {
        return jdbc.sql("""
                        SELECT rr.*, s.public_id AS resource_public_id FROM recurring_reservations rr
                        JOIN resources s ON s.id = rr.resource_id
                        WHERE rr.club_id = :club AND rr.public_id = :id
                        """ + (lock ? " FOR UPDATE OF rr" : ""))
                .param("club", club.id())
                .param("id", recurrenceId)
                .query((rs, n) -> new Rule(rs.getLong("id"), rs.getObject("public_id", UUID.class),
                        rs.getLong("resource_id"), rs.getObject("resource_public_id", UUID.class),
                        rs.getLong("owner_user_id"), rs.getString("name"),
                        new Schedule(rs.getInt("weekday"), rs.getInt("start_hour"), rs.getInt("end_hour")),
                        rs.getObject("starts_on", LocalDate.class), rs.getObject("ends_on", LocalDate.class),
                        rs.getTimestamp("canceled_at") != null))
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.RECURRENCE_NOT_FOUND));
    }

    /** 멤버십 행을 user_id 순으로 잡는다 (상태는 보지 않음) */
    private void lockMemberships(ReservationStore.ClubRow club, Set<Long> userIds) {
        jdbc.sql("""
                        SELECT user_id FROM club_memberships WHERE club_id = :club AND user_id IN (:users)
                        ORDER BY user_id FOR SHARE
                        """)
                .param("club", club.id())
                .param("users", userIds.stream().sorted().toList())
                .query(Long.class)
                .list();
    }

    private static void checkSchedule(Schedule schedule) {
        if (schedule.weekday() < 1 || schedule.weekday() > 7 || schedule.startHour() < 0
                || schedule.startHour() >= schedule.endHour() || schedule.endHour() > 24) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
    }

    private void notify(List<Long> to, NotificationType type, long recurrenceId, long subjectUserId, long actorId,
            Instant now) {
        List<Long> recipients = to.stream().filter(u -> u != actorId).distinct().toList();
        if (!recipients.isEmpty()) {
            notifications.write(recipients, type, NotificationTarget.recurringReservation(recurrenceId),
                    subjectUserId, actorId, now);
        }
    }

    static final String VIEW_SELECT = """
            SELECT rr.*, s.public_id AS resource_public_id, s.name AS resource_name,
                   u.public_id AS owner_public_id, COALESCE(m.nickname, u.nickname) AS owner_nickname
            FROM recurring_reservations rr
            JOIN clubs c ON c.id = rr.club_id
            JOIN resources s ON s.id = rr.resource_id
            JOIN users u ON u.id = rr.owner_user_id
            LEFT JOIN club_memberships m ON m.club_id = rr.club_id AND m.user_id = rr.owner_user_id
            """;

    private RecurringReservationView view(long id, List<LocalDate> skipped) {
        return jdbc.sql(VIEW_SELECT + " WHERE rr.id = :id")
                .param("id", id)
                .query((rs, n) -> view(rs, skipped))
                .single();
    }

    private static RecurringReservationView view(ResultSet rs, List<LocalDate> skipped) throws SQLException {
        return new RecurringReservationView(rs.getObject("public_id", UUID.class),
                rs.getObject("resource_public_id", UUID.class), rs.getString("resource_name"), rs.getString("name"),
                rs.getInt("weekday"), rs.getInt("start_hour"), rs.getInt("end_hour"),
                rs.getObject("starts_on", LocalDate.class), rs.getObject("ends_on", LocalDate.class),
                new ReservationView.ReservationOwner(rs.getObject("owner_public_id", UUID.class),
                        rs.getString("owner_nickname")),
                skipped);
    }
}
