package scene.club;

import java.sql.Timestamp;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import scene.user.WithdrawalCompleted;
import scene.user.WithdrawalRequested;

/**
 * 탈퇴할 때 동아리 소속. 소유자는 여기까지 오지 않는다 (부르는 쪽이 막는다). 동아리 · 소속 행은 부르는 쪽이 이미 잡았다.
 * 소속 행 자체는 글 · 예약이 가리켜서 남기고, 이름을 비운다.
 */
@Component
class MembershipWithdrawal {

    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;

    MembershipWithdrawal(JdbcClient jdbc, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.events = events;
    }

    /** 대기 중인 가입 신청은 취소한다. 활동 중인 소속은 30일 동안 그대로 (돌아올 수 있다) */
    @EventListener
    void requested(WithdrawalRequested event) {
        jdbc.sql("""
                        WITH canceled AS (
                            UPDATE club_memberships
                            SET status = 'INACTIVE', end_reason = 'CANCELED', apply_reason = NULL,
                                apply_answers = NULL, updated_at = :now
                            WHERE user_id = :user AND status = 'PENDING'
                            RETURNING club_id)
                        INSERT INTO membership_history (club_id, user_id, action, actor_user_id, created_at)
                        SELECT club_id, :user, 'CANCELED', :user, :now FROM canceled
                        """)
                .param("now", Timestamp.from(event.at()))
                .param("user", event.userId())
                .update();
    }

    /**
     * 활동 중인 소속을 끝내고, 모든 소속(예전 것 포함)의 동아리 닉네임 · 소개 · 사진 · 기수를 비운다.
     * 예약 · 이력 · 알림은 동아리 닉네임을 먼저 보여 주므로, 회원 닉네임만 비우면 이름이 남는다.
     */
    @EventListener
    void completed(WithdrawalCompleted event) {
        Timestamp now = Timestamp.from(event.at());
        List<Long> clubs = jdbc.sql("""
                        INSERT INTO membership_history (club_id, user_id, action, actor_user_id, from_role_id,
                                                        from_role_name, created_at)
                        SELECT m.club_id, m.user_id, 'WITHDRAWN', m.user_id, m.role_id, r.name, :now
                        FROM club_memberships m JOIN club_roles r ON r.id = m.role_id
                        WHERE m.user_id = :user AND m.status = 'ACTIVE'
                        ORDER BY m.club_id
                        RETURNING club_id
                        """)
                .param("now", now)
                .param("user", event.userId())
                .query(Long.class)
                .list();
        jdbc.sql("""
                        UPDATE club_memberships
                        SET status = 'INACTIVE', role_id = NULL, end_reason = 'WITHDRAWN', updated_at = :now
                        WHERE user_id = :user AND status = 'ACTIVE'
                        """)
                .param("now", now)
                .param("user", event.userId())
                .update();
        // 전에 한 사람만 쓰던 역할의 기록에 남은 그 사람
        jdbc.sql("UPDATE club_role_history SET member_user_id = NULL WHERE member_user_id = :user")
                .param("user", event.userId())
                .update();
        jdbc.sql("""
                        UPDATE club_memberships SET nickname = NULL, bio = NULL, profile_photo_id = NULL,
                                                    cohort = NULL
                        WHERE user_id = :user
                        """)
                .param("user", event.userId())
                .update();
        // 거절 · 강퇴할 때 운영진이 이 사람에 대해 적은 이유
        jdbc.sql("UPDATE membership_history SET reason = NULL WHERE user_id = :user AND reason IS NOT NULL")
                .param("user", event.userId())
                .update();
        for (long club : clubs) {
            events.publishEvent(new MembershipEnded(club, event.userId(), event.userId(), event.at()));
        }
    }
}
