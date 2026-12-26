package scene.reservation;

import java.util.List;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import scene.club.MembershipEnded;
import scene.photo.PhotoService;
import scene.user.WithdrawalCompleted;
import scene.user.WithdrawalRequested;

/** 탈퇴할 때 예약. 앞으로의 예약은 동아리를 나갈 때와 똑같이 신청하자마자 정리한다 */
@Component
class ReservationWithdrawal {

    private final JdbcClient jdbc;
    private final ReservationCleanup cleanup;
    private final PhotoService photos;

    ReservationWithdrawal(JdbcClient jdbc, ReservationCleanup cleanup, PhotoService photos) {
        this.jdbc = jdbc;
        this.cleanup = cleanup;
        this.photos = photos;
    }

    @EventListener
    void requested(WithdrawalRequested event) {
        List<Long> clubs = jdbc.sql("""
                        SELECT m.club_id FROM club_memberships m
                        JOIN clubs c ON c.id = m.club_id AND c.deleted_at IS NULL
                        WHERE m.user_id = :user AND m.status = 'ACTIVE' ORDER BY m.club_id
                        """)
                .param("user", event.userId())
                .query(Long.class)
                .list();
        for (long club : clubs) {
            cleanup.memberLeft(new MembershipEnded(club, event.userId(), event.userId(), event.at()));
        }
    }

    /**
     * 지난 예약은 동아리 기록이라 행과 시간만 남긴다: 제목 · 거절 사유 · 주의사항에 동의한 기록을 비우고 함께 쓰는 사람에서 뺀다.
     * 사용 후 기록은 메시지 · 사진까지 지운다
     */
    @EventListener
    void completed(WithdrawalCompleted event) {
        jdbc.sql("""
                        UPDATE reservations SET memo = NULL, reject_reason = NULL, reject_reason_shared = false
                        WHERE owner_user_id = :user AND (memo IS NOT NULL OR reject_reason IS NOT NULL)
                        """)
                .param("user", event.userId())
                .update();
        // 동의는 신청한 사람이 한 것 (담당자를 바꿔도 남는다)
        jdbc.sql("""
                        UPDATE reservations SET notice_agreed_at = NULL, notice_agreed_hash = NULL
                        WHERE created_by_user_id = :user AND notice_agreed_at IS NOT NULL
                        """)
                .param("user", event.userId())
                .update();
        jdbc.sql("DELETE FROM reservation_participants WHERE user_id = :user").param("user", event.userId()).update();
        List<Long> returns = jdbc.sql("""
                        SELECT rt.reservation_id FROM reservation_returns rt
                        JOIN reservations r ON r.id = rt.reservation_id
                        WHERE r.owner_user_id = :user
                        """)
                .param("user", event.userId())
                .query(Long.class)
                .list();
        if (returns.isEmpty()) {
            return;
        }
        photos.discardReturnPhotos(returns);
        jdbc.sql("DELETE FROM reservation_return_photos WHERE reservation_id IN (:ids)").param("ids", returns).update();
        jdbc.sql("DELETE FROM reservation_returns WHERE reservation_id IN (:ids)").param("ids", returns).update();
    }
}
