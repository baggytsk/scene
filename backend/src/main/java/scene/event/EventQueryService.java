package scene.event;

import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.SceneAuthentication;
import scene.photo.PhotoKeys;
import scene.photo.PhotoUrls;

/** 행사 상세. 공개 행사는 누구나, 검수 대기 · 반려 행사는 행사 관리자 · 서비스 관리자만 (아니면 없는 것처럼 404) */
@Service
public class EventQueryService {

    private final JdbcClient jdbc;
    private final EventStore store;
    private final EventAccess access;
    private final PhotoUrls photoUrls;

    EventQueryService(JdbcClient jdbc, EventStore store, EventAccess access, PhotoUrls photoUrls) {
        this.jdbc = jdbc;
        this.store = store;
        this.access = access;
        this.photoUrls = photoUrls;
    }

    @NoEventManager("공개 상세: 상태에 따라 서비스가 가린다")
    @Transactional(readOnly = true)
    public EventDetail detail(UUID eventId, @Nullable SceneAuthentication user) {
        EventStore.Row row = jdbc.sql("SELECT " + EventStore.EVENT_COLUMNS + " FROM events e WHERE e.public_id = :event")
                .param("event", eventId)
                .query((rs, n) -> EventStore.row(rs))
                .optional()
                .filter(r -> !r.deleted())
                .orElseThrow(() -> new SceneException(ErrorCode.EVENT_NOT_FOUND));
        return detail(row, user);
    }

    /** 내부 ID로 (만들기 · 고치기 응답) */
    EventDetail detail(long eventId, SceneAuthentication user) {
        EventStore.Row row = jdbc.sql("SELECT " + EventStore.EVENT_COLUMNS + " FROM events e WHERE e.id = :event")
                .param("event", eventId)
                .query((rs, n) -> EventStore.row(rs))
                .single();
        return detail(row, user);
    }

    private EventDetail detail(EventStore.Row row, @Nullable SceneAuthentication user) {
        boolean manageable = user != null && access.manages(row.id(), user.userId());
        boolean admin = user != null && user.serviceAdmin();
        boolean open = row.status() == EventStatus.PUBLISHED || row.status() == EventStatus.CANCELED;
        if (!open && !manageable && !admin) {
            throw new SceneException(ErrorCode.EVENT_NOT_FOUND);
        }
        EventDetail.Manage manage = manageable || admin
                ? new EventDetail.Manage(manageable, row.version(), lastReview(row.id())) : null;
        List<EventDetail.Poster> posters = store.posters(row.id()).stream()
                .map(p -> new EventDetail.Poster(p.publicId(), photoUrls.published(p.publicId(), PhotoKeys.Variant.DISPLAY),
                        photoUrls.published(p.publicId(), PhotoKeys.Variant.THUMB)))
                .toList();
        EventFields f = row.fields();
        return new EventDetail(row.publicId(), row.status(), row.kind(), row.title(), f.startsAt(), f.endsAt(),
                f.region(), f.placeName(), f.address(), row.paid(), f.applyMethod(), f.onsiteAlso(), f.externalUrl(),
                store.genres(row.id()), posters, row.description(), row.eligibility(), row.notes(), row.instagramUrl(),
                row.lineup(), host(row), row.publishedAt(), row.canceledAt(), manage);
    }

    private EventDetail.Host host(EventStore.Row row) {
        if (row.hostClubId() != null) {
            return jdbc.sql("SELECT public_id, name FROM clubs WHERE id = :club")
                    .param("club", row.hostClubId())
                    .query((rs, n) -> new EventDetail.Host(
                            new EventDetail.HostClub(rs.getObject("public_id", UUID.class), rs.getString("name")), null))
                    .single();
        }
        String nickname = jdbc.sql("SELECT nickname FROM users WHERE id = :user AND status IN ('ACTIVE', 'SUSPENDED')")
                .param("user", row.createdBy())
                .query(String.class)
                .optional()
                .orElse(null);
        return new EventDetail.Host(null, nickname);
    }

    private EventDetail.@Nullable Review lastReview(long eventId) {
        return jdbc.sql("""
                        SELECT public_id, kind, status, version, reject_reason, reviewed_at FROM event_revisions
                        WHERE event_id = :event ORDER BY id DESC LIMIT 1
                        """)
                .param("event", eventId)
                .query((rs, n) -> new EventDetail.Review(rs.getObject("public_id", UUID.class),
                        RevisionKind.valueOf(rs.getString("kind")), RevisionStatus.valueOf(rs.getString("status")),
                        rs.getInt("version"), rs.getString("reject_reason"),
                        EventStore.nullableInstant(rs, "reviewed_at")))
                .optional()
                .orElse(null);
    }
}
