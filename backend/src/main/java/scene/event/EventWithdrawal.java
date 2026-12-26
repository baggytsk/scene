package scene.event;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;
import scene.user.MemberSuspended;
import scene.user.WithdrawalCompleted;
import scene.user.WithdrawalRequested;

/** 탈퇴하거나 정지될 때 행사 신청 · 내 개인 행사 · 댓글. 동아리 이름으로 올린 행사는 동아리 것, 모은 행사는 서비스 것이라 건드리지 않는다 */
@Component
class EventWithdrawal {

    /** 제목 · 장소 · 댓글 본문은 비울 수 없는 칸이라 (1자 이상) */
    private static final String ERASED = "(지워진 행사)";
    private static final String ERASED_COMMENT = "(지워진 댓글)";

    private final JdbcClient jdbc;
    private final EventStore events;
    private final EventApplicationStore applications;
    private final EventAccess access;
    private final NotificationWriter notifications;

    EventWithdrawal(JdbcClient jdbc, EventStore events, EventApplicationStore applications, EventAccess access,
            NotificationWriter notifications) {
        this.jdbc = jdbc;
        this.events = events;
        this.applications = applications;
        this.access = access;
        this.notifications = notifications;
    }

    @EventListener
    void requested(WithdrawalRequested event) {
        cancelApplications(event.userId(), ApplicationView.CancelReason.WITHDRAWAL, event.at());
        closeHosted(event.userId(), event.at());
    }

    @EventListener
    void suspended(MemberSuspended event) {
        cancelApplications(event.userId(), ApplicationView.CancelReason.SUSPENSION, event.at());
        if (event.permanent()) {
            closeHosted(event.userId(), event.at());
        }
    }

    /** 시작 전 행사의 내 신청. 자리를 돌려주고, 유료면 주최자에게 환불 대상으로 알린다 (본인 취소와 같음) */
    private void cancelApplications(long userId, ApplicationView.CancelReason reason, Instant now) {
        List<Long> applied = jdbc.sql("""
                        SELECT e.id FROM events e
                        WHERE e.id IN (SELECT event_id FROM event_applications WHERE user_id = :user AND status = 'APPLIED')
                          AND e.status = 'PUBLISHED' AND e.deleted_at IS NULL AND CASE WHEN e.weekly_days IS NULL THEN e.starts_at ELSE e.last_ends_at END > :now
                        ORDER BY e.id FOR SHARE
                        """)
                .param("user", userId)
                .param("now", Timestamp.from(now))
                .query(Long.class)
                .list();
        for (long eventId : applied) {
            applications.mine(eventId, userId, true).ifPresent(mine -> {
                applications.cancel(mine.id(), reason.name(), now);
                applications.release(mine.ticketId());
                if (mine.price() > 0) {
                    notifications.write(access.managers(eventId), NotificationType.EVENT_APPLICATION_CANCELED,
                            NotificationTarget.event(eventId), userId, userId, now);
                }
            });
        }
    }

    /** 끝나지 않은 내 개인 행사: 공개된 것은 취소하고 신청자에게 알림, 검수 중 · 반려된 것은 지움 */
    private void closeHosted(long userId, Instant now) {
        List<Long> hosted = jdbc.sql("""
                        SELECT id FROM events
                        WHERE created_by_user_id = :user AND host_club_id IS NULL AND host_name IS NULL AND deleted_at IS NULL
                          AND status <> 'CANCELED' AND last_ends_at > :now
                        ORDER BY id
                        """)
                .param("user", userId)
                .param("now", Timestamp.from(now))
                .query(Long.class)
                .list();
        for (long eventId : hosted) {
            EventStore.Row row = events.lock(eventId);
            if (row.deleted() || row.status() == EventStatus.CANCELED) {
                continue;
            }
            events.withdrawPending(eventId, now);
            if (row.status() == EventStatus.PUBLISHED) {
                events.cancel(eventId, now);
                notifications.write(applications.applicants(eventId), NotificationType.EVENT_CANCELED,
                        NotificationTarget.event(eventId), null, null, now);
            } else {
                events.delete(eventId, now, false);
            }
        }
    }

    @EventListener
    void completed(WithdrawalCompleted event) {
        long user = event.userId();
        Timestamp now = Timestamp.from(event.at());
        jdbc.sql("DELETE FROM event_likes WHERE user_id = :user").param("user", user).update();
        jdbc.sql("DELETE FROM event_scraps WHERE user_id = :user").param("user", user).update();
        jdbc.sql("DELETE FROM event_applied_marks WHERE user_id = :user").param("user", user).update();
        jdbc.sql("DELETE FROM event_comment_likes WHERE user_id = :user").param("user", user).update();
        jdbc.sql("""
                        UPDATE event_applications
                        SET contact = NULL, affiliation = NULL, depositor_name = NULL, answers = NULL, purged_at = :now
                        WHERE user_id = :user AND purged_at IS NULL
                        """)
                .param("now", now)
                .param("user", user)
                .update();
        jdbc.sql("""
                        UPDATE event_application_forms
                        SET bank_name = NULL, account_number = NULL, account_holder = NULL
                        WHERE bank_name IS NOT NULL AND event_id IN (
                            SELECT id FROM events WHERE created_by_user_id = :user AND host_club_id IS NULL AND host_name IS NULL)
                        """)
                .param("user", user)
                .update();
        if (event.deletePosts()) {
            jdbc.sql("""
                            SELECT id FROM events
                            WHERE created_by_user_id = :user AND host_club_id IS NULL AND host_name IS NULL AND deleted_at IS NULL ORDER BY id
                            """)
                    .param("user", user)
                    .query(Long.class)
                    .list()
                    .forEach(id -> events.delete(id, event.at(), false));
            jdbc.sql("UPDATE event_comments SET deleted_at = :now WHERE author_user_id = :user AND deleted_at IS NULL")
                    .param("now", now)
                    .param("user", user)
                    .update();
        }
        eraseDeleted(user);
    }

    /** 지운 댓글 · 지운 개인 행사의 내용 (예전에 지운 것도). 개인 행사의 장소는 집 주소일 수 있다 */
    private void eraseDeleted(long user) {
        jdbc.sql("UPDATE event_comments SET body = :erased WHERE author_user_id = :user AND deleted_at IS NOT NULL")
                .param("erased", ERASED_COMMENT)
                .param("user", user)
                .update();
        jdbc.sql("""
                        UPDATE events
                        SET title = :erased, place_name = :erased, address = :erased, description = NULL,
                            eligibility = NULL, notes = NULL, instagram_url = NULL, lineup = NULL,
                            external_url = CASE WHEN external_url IS NOT NULL THEN :erased END
                        WHERE created_by_user_id = :user AND host_club_id IS NULL AND host_name IS NULL AND deleted_at IS NOT NULL
                        """)
                .param("erased", ERASED)
                .param("user", user)
                .update();
        jdbc.sql("""
                        UPDATE event_revisions
                        SET place_name = :erased, address = :erased,
                            external_url = CASE WHEN external_url IS NOT NULL THEN :erased END
                        WHERE kind = 'CHANGE' AND event_id IN (
                            SELECT id FROM events
                            WHERE created_by_user_id = :user AND host_club_id IS NULL AND host_name IS NULL AND deleted_at IS NOT NULL)
                        """)
                .param("erased", ERASED)
                .param("user", user)
                .update();
    }
}
