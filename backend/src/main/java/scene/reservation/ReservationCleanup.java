package scene.reservation;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import scene.club.ClubDeleted;
import scene.club.MembershipEnded;
import scene.notification.NotificationType;

/**
 * 동아리 쪽 상태가 바뀔 때 예약을 정리한다 (overview '상태가 바뀔 때 함께 하는 일').
 * 같은 트랜잭션에서 동기로 돈다. 동아리 행은 부른 쪽이 이미 잡았다 (나가기 · 강퇴 {@code FOR SHARE}, 삭제 {@code FOR UPDATE}).
 * 지운 동아리도 다뤄야 하므로 공개 ID · 동아리 권한 메서드를 거치지 않고 내부 ID로 바로 쓴다
 */
@Component
class ReservationCleanup {

    private final ReservationStore store;
    private final JdbcClient jdbc;

    ReservationCleanup(ReservationStore store, JdbcClient jdbc) {
        this.store = store;
        this.jdbc = jdbc;
    }

    /** 그 사람이 담당자인 시작 전 일반 예약은 취소, 시작 전 예약의 함께하는 사람에서는 빠진다. 정기 회차는 9번 */
    @EventListener
    void memberLeft(MembershipEnded event) {
        List<ReservationStore.Changed> canceled = jdbc.sql("""
                        UPDATE reservations
                        SET status = 'CANCELED', end_reason = 'MEMBER_LEFT', decided_by_user_id = :actor,
                            decided_at = :now, updated_at = :now
                        WHERE club_id = :club AND owner_user_id = :user AND kind = 'RESERVATION'
                          AND recurrence_id IS NULL AND status IN ('PENDING', 'CONFIRMED') AND starts_at > :now
                        RETURNING id, owner_user_id, kind
                        """)
                .param("actor", event.actorId())
                .param("now", Timestamp.from(event.at()))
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
                .param("now", Timestamp.from(event.at()))
                .update();
        if (canceled.isEmpty()) {
            return;
        }
        ReservationStore.ClubRow club = jdbc.sql("SELECT id, owner_user_id FROM clubs WHERE id = :club")
                .param("club", event.clubId())
                .query((rs, n) -> new ReservationStore.ClubRow(rs.getLong(1), rs.getLong(2)))
                .single();
        List<Long> approvers = store.approvers(club);
        for (ReservationStore.Changed c : canceled) {
            // 함께하는 사람 + 예약 승인 권한자. 나간 사람 본인 · 강퇴한 사람은 뺀다
            List<Long> to = new ArrayList<>(store.people(c.id()));
            to.addAll(approvers);
            to.remove(Long.valueOf(event.userId()));
            store.notify(to, NotificationType.RESERVATION_CANCELED, c.id(), event.userId(), event.actorId(),
                    event.at());
        }
    }

    /** 시작 전 대기 · 확정 · 차단을 모두 취소하고 공간을 지운다 (알림 없음) */
    @EventListener
    void clubDeleted(ClubDeleted event) {
        Timestamp now = Timestamp.from(event.at());
        jdbc.sql("""
                        UPDATE reservations
                        SET status = 'CANCELED', end_reason = 'CLUB_DELETED', decided_by_user_id = :actor,
                            decided_at = :now, updated_at = :now
                        WHERE club_id = :club AND status IN ('PENDING', 'CONFIRMED') AND starts_at > :now
                        """)
                .param("actor", event.actorId())
                .param("now", now)
                .param("club", event.clubId())
                .update();
        jdbc.sql("UPDATE resources SET deleted_at = :now, updated_at = :now WHERE club_id = :club AND deleted_at IS NULL")
                .param("now", now)
                .param("club", event.clubId())
                .update();
    }
}
