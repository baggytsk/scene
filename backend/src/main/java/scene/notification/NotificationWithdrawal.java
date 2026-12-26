package scene.notification;

import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import scene.user.WithdrawalCompleted;

/** 탈퇴를 마치면 내 알림함을 지운다. 남의 알림함은 그대로: 이름은 볼 때마다 읽으므로 저절로 가려진다 */
@Component
class NotificationWithdrawal {

    private final JdbcClient jdbc;

    NotificationWithdrawal(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @EventListener
    void completed(WithdrawalCompleted event) {
        jdbc.sql("DELETE FROM notifications WHERE user_id = :user").param("user", event.userId()).update();
        jdbc.sql("DELETE FROM notification_choices WHERE user_id = :user").param("user", event.userId()).update();
    }
}
