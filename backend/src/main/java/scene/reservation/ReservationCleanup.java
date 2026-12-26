package scene.reservation;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import scene.club.ClubDeleted;
import scene.club.MembershipEnded;
import scene.common.time.SceneTime;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;

/**
 * 동아리 쪽 상태가 바뀔 때 예약을 정리한다 (overview '상태가 바뀔 때 함께 하는 일').
 * 같은 트랜잭션에서 동기로 돈다. 동아리 행은 부른 쪽이 이미 잡았다 (나가기 · 강퇴 {@code FOR SHARE}, 삭제 {@code FOR UPDATE}).
 * 지운 동아리도 다뤄야 하므로 공개 ID · 동아리 권한 메서드를 거치지 않고 내부 ID로 바로 쓴다
 */
@Component
class ReservationCleanup {

    private final ReservationStore store;
    private final JdbcClient jdbc;
    private final NotificationWriter notifications;

    ReservationCleanup(ReservationStore store, JdbcClient jdbc, NotificationWriter notifications) {
        this.store = store;
        this.jdbc = jdbc;
        this.notifications = notifications;
    }

    /**
     * 그 사람이 담당자인 시작 전 일반 예약은 취소, 시작 전 예약의 함께하는 사람에서는 빠진다.
     * 정기 예약의 함께 쓰는 부원에서도 뺀다 (탈퇴 신청 때도: 취소해도 회차가 돌아오지 않아 명단만 남으면 어긋난다).
     * 정기 예약과 그 회차는 취소하지 않고 동아리 소유자에게 넘긴다 (규칙 행을 회차보다 먼저 쓴다)
     */
    @EventListener
    void memberLeft(MembershipEnded event) {
        Timestamp now = Timestamp.from(event.at());
        ReservationStore.ClubRow club = jdbc.sql("SELECT id, owner_user_id FROM clubs WHERE id = :club")
                .param("club", event.clubId())
                .query((rs, n) -> new ReservationStore.ClubRow(rs.getLong(1), rs.getLong(2)))
                .single();
        List<Long> rules = jdbc.sql("""
                        UPDATE recurring_reservations SET owner_user_id = :newOwner, updated_at = :now
                        WHERE club_id = :club AND owner_user_id = :user AND canceled_at IS NULL
                          AND ends_on >= :today
                        RETURNING id
                        """)
                .param("newOwner", club.ownerUserId())
                .param("now", now)
                .param("club", event.clubId())
                .param("user", event.userId())
                .param("today", SceneTime.date(event.at()))
                .query(Long.class)
                .list();
        record Moved(long id, long recurrenceId) {
        }
        List<Moved> moved = jdbc.sql("""
                        UPDATE reservations SET owner_user_id = :newOwner, updated_at = :now
                        WHERE club_id = :club AND owner_user_id = :user AND recurrence_id IS NOT NULL
                          AND status IN ('PENDING', 'CONFIRMED') AND starts_at > :now
                        RETURNING id, recurrence_id
                        """)
                .param("newOwner", club.ownerUserId())
                .param("now", now)
                .param("club", event.clubId())
                .param("user", event.userId())
                .query((rs, n) -> new Moved(rs.getLong(1), rs.getLong(2)))
                .list();
        List<ReservationStore.Changed> canceled = jdbc.sql("""
                        UPDATE reservations
                        SET status = 'CANCELED', end_reason = 'MEMBER_LEFT', decided_by_user_id = :actor,
                            decided_at = :now, updated_at = :now
                        WHERE club_id = :club AND owner_user_id = :user AND kind = 'RESERVATION'
                          AND recurrence_id IS NULL AND status IN ('PENDING', 'CONFIRMED')
                          AND (starts_at > :now
                               OR (status = 'PENDING' AND starts_at > :itemOpenAfter
                                   AND resource_id IN (SELECT id FROM resources WHERE club_id = :club AND kind = 'ITEM')))
                        RETURNING id, owner_user_id, kind
                        """)
                .param("actor", event.actorId())
                .param("now", now)
                .param("itemOpenAfter", Timestamp.from(ResourceKind.ITEM.openAfter(event.at())))
                .param("club", event.clubId())
                .param("user", event.userId())
                .query((rs, n) -> ReservationStore.changed(rs))
                .list();
        jdbc.sql("""
                        DELETE FROM reservation_participants p USING reservations r
                        WHERE p.reservation_id = r.id AND p.club_id = :club AND p.user_id = :user
                          AND r.starts_at > :now
                        """)
                .param("club", event.clubId())
                .param("user", event.userId())
                .param("now", now)
                .update();
        // 넘겨받은 소유자가 함께 쓰는 사람이었으면 담당자로만 남긴다
        jdbc.sql("""
                        DELETE FROM recurring_reservation_members rm USING recurring_reservations rr
                        WHERE rr.id = rm.recurrence_id AND rm.club_id = :club
                          AND (rm.user_id = :user OR rm.user_id = rr.owner_user_id)
                        """)
                .param("club", event.clubId())
                .param("user", event.userId())
                .update();
        if (!moved.isEmpty()) {
            jdbc.sql("""
                            DELETE FROM reservation_participants
                            WHERE reservation_id IN (:moved) AND user_id = :newOwner
                            """)
                    .param("moved", moved.stream().map(Moved::id).toList())
                    .param("newOwner", club.ownerUserId())
                    .update();
        }
        notifyUnreturned(club, event);
        if (canceled.isEmpty() && rules.isEmpty() && moved.isEmpty()) {
            return;
        }
        List<Long> approvers = store.approvers(club);
        for (ReservationStore.Changed c : canceled) {
            // 함께하는 사람 + 예약 승인 권한자. 나간 사람 본인 · 강퇴한 사람은 뺀다
            List<Long> to = new ArrayList<>(store.people(c.id()));
            to.addAll(approvers);
            to.remove(Long.valueOf(event.userId()));
            store.notify(to, NotificationType.RESERVATION_CANCELED, c.id(), event.userId(), event.actorId(),
                    event.at());
        }
        List<Long> toApprovers = approvers.stream()
                .filter(u -> u != event.userId() && u != event.actorId())
                .toList();
        for (long rule : rules) {
            if (!toApprovers.isEmpty()) {
                notifications.write(toApprovers, NotificationType.RECURRING_RESERVATION_OWNER_CHANGED,
                        NotificationTarget.recurringReservation(rule), event.userId(), event.actorId(), event.at());
            }
        }
        // 규칙은 그대로인데 회차 하나만 담당하던 경우: 넘겨받은 소유자에게 회차마다
        for (Moved m : moved) {
            if (!rules.contains(m.recurrenceId())) {
                store.notify(List.of(club.ownerUserId()), NotificationType.RESERVATION_ASSIGNED, m.id(),
                        club.ownerUserId(), event.actorId(), event.at());
            }
        }
    }

    /** 빌린 채 나간 물품은 그대로 두고 예약 승인 권한자(내보낸 사람도)에게 알린다. 늦은 반납 알림과 같은 키라 한 번만 간다 */
    private void notifyUnreturned(ReservationStore.ClubRow club, MembershipEnded event) {
        record Loan(long id, Instant endsAt) {
        }
        List<Loan> loans = jdbc.sql("""
                        SELECT r.id, r.ends_at FROM reservations r
                        JOIN resources s ON s.id = r.resource_id AND s.kind = 'ITEM'
                        WHERE r.club_id = :club AND r.owner_user_id = :user AND r.status = 'CONFIRMED'
                          AND r.starts_at <= :now
                        """)
                .param("club", event.clubId())
                .param("user", event.userId())
                .param("now", Timestamp.from(event.at()))
                .query((rs, n) -> new Loan(rs.getLong(1), rs.getTimestamp(2).toInstant()))
                .list();
        for (Loan loan : loans) {
            List<Long> to = store.approvers(club).stream().filter(u -> u != event.userId()).toList();
            store.notify(to, NotificationType.ITEM_OVERDUE, loan.id(), event.userId(), null, loan.endsAt());
        }
    }

    /** 정기 예약 · 시작 전 대기 · 확정 · 차단을 모두 취소하고 공간을 지운다 (알림 없음) */
    @EventListener
    void clubDeleted(ClubDeleted event) {
        Timestamp now = Timestamp.from(event.at());
        jdbc.sql("UPDATE recurring_reservations SET canceled_at = :now, updated_at = :now "
                        + "WHERE club_id = :club AND canceled_at IS NULL")
                .param("now", now)
                .param("club", event.clubId())
                .update();
        jdbc.sql("""
                        UPDATE reservations
                        SET status = 'CANCELED', end_reason = 'CLUB_DELETED', decided_by_user_id = :actor,
                            decided_at = :now, updated_at = :now
                        WHERE club_id = :club AND status IN ('PENDING', 'CONFIRMED')
                          AND (starts_at > :now
                               OR (status = 'PENDING' AND starts_at > :itemOpenAfter
                                   AND resource_id IN (SELECT id FROM resources WHERE club_id = :club AND kind = 'ITEM')))
                        """)
                .param("actor", event.actorId())
                .param("now", now)
                .param("itemOpenAfter", Timestamp.from(ResourceKind.ITEM.openAfter(event.at())))
                .param("club", event.clubId())
                .update();
        jdbc.sql("UPDATE resources SET deleted_at = :now, updated_at = :now WHERE club_id = :club AND deleted_at IS NULL")
                .param("now", now)
                .param("club", event.clubId())
                .update();
    }
}
