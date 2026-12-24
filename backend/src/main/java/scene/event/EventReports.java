package scene.event;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import scene.notification.NotificationTarget;
import scene.notification.NotificationType;
import scene.notification.NotificationWriter;
import scene.report.ReportTargetType;
import scene.report.ReportableContent;

/** 신고된 행사. 작성자는 등록한 사람. 신청 양식의 입금 계좌는 사본에 넣지 않는다 */
@Component
class EventReports implements ReportableContent {

    private final JdbcClient jdbc;
    private final EventStore store;
    private final EventApplicationStore applications;
    private final NotificationWriter notifications;

    EventReports(JdbcClient jdbc, EventStore store, EventApplicationStore applications,
            NotificationWriter notifications) {
        this.jdbc = jdbc;
        this.store = store;
        this.applications = applications;
        this.notifications = notifications;
    }

    @Override
    public ReportTargetType type() {
        return ReportTargetType.EVENT;
    }

    @Override
    public Optional<Found> find(UUID targetId, long viewerId, @Nullable UUID clubId) {
        return jdbc.sql("""
                        SELECT id FROM events
                        WHERE public_id = :event AND deleted_at IS NULL AND status IN ('PUBLISHED', 'CANCELED')
                        """)
                .param("event", targetId)
                .query((rs, n) -> new Found(rs.getLong("id"), null))
                .optional();
    }

    @Override
    public Optional<Content> current(long id, @Nullable Long clubId) {
        EventStore.Row row = store.find(id);
        if (row.deleted()) {
            return Optional.empty();
        }
        return Optional.of(new Content(row.createdBy(),
                Content.lines(row.title(), row.fields().placeName(), row.fields().address(), row.description(),
                        row.eligibility(), row.notes(), row.lineup(), row.fields().externalUrl(), row.instagramUrl()),
                store.posters(id).stream().map(EventStore.Poster::id).toList()));
    }

    /** 공개 중이고 안 끝났으면 신청자에게 취소를 알리고 지운다 */
    @Override
    public void remove(long id, long adminId, Instant now) {
        EventStore.Row row = store.lock(id);
        if (row.deleted()) {
            return;
        }
        store.withdrawPending(id, now);
        if (row.status() == EventStatus.PUBLISHED) {
            store.cancel(id, now);
            if (row.fields().endsAt().isAfter(now)) {
                notifications.write(applications.applicants(id), NotificationType.EVENT_CANCELED,
                        NotificationTarget.event(id), null, null, now);
            }
        }
        store.delete(id, now, row.collected());
    }
}
