package scene.event;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.club.ClubPermission;
import scene.club.RequiresClubPermission;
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
    private final Clock clock;

    /** 한 사람 · 한 동아리의 행사는 수십 개라 커서 없이 */
    static final int MANAGED_LIMIT = 50;

    EventQueryService(JdbcClient jdbc, EventStore store, EventAccess access, PhotoUrls photoUrls, Clock clock) {
        this.jdbc = jdbc;
        this.store = store;
        this.access = access;
        this.photoUrls = photoUrls;
        this.clock = clock;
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
                ? new EventDetail.Manage(manageable, row.version(), lastReview(row.id()),
                        store.pendingChange(row.id()).map(EventStore.Change::fields).orElse(row.fields())) : null;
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

    public enum When {
        /** 아직 안 끝난 행사, 시작순 */
        UPCOMING,
        /** 끝난 행사, 시작 역순 */
        PAST
    }

    /** 관리 목록 항목 (내가 연 행사 · 동아리 행사). 모든 상태, 지운 행사는 빠짐 */
    public record ManagedEvent(UUID eventId, String title, EventKind kind, EventStatus status, Instant startsAt,
            Instant endsAt, @Nullable String posterThumbnailUrl, @Nullable ManagedReview review) {
    }

    public record ManagedEvents(List<ManagedEvent> items) {
    }

    /** 마지막 검수 회차의 종류 · 상태 (검수 대기 · 반려 표시) */
    public record ManagedReview(RevisionKind kind, RevisionStatus status) {
    }

    /** 내가 등록한 개인 행사 (FN-10 '내가 연 행사'). 동아리 행사는 동아리 관리에서 */
    @Transactional(readOnly = true)
    public ManagedEvents hosted(SceneAuthentication user, When when) {
        return managed("e.created_by_user_id = :owner AND e.host_club_id IS NULL", user.userId(), when);
    }

    /** 그 동아리 명의 행사 (동아리 관리 권한) */
    @RequiresClubPermission(ClubPermission.CLUB_MANAGE)
    @Transactional(readOnly = true)
    public ManagedEvents clubEvents(UUID clubId, When when) {
        long club = jdbc.sql("SELECT id FROM clubs WHERE public_id = :club")
                .param("club", clubId)
                .query(Long.class)
                .single();
        return managed("e.host_club_id = :owner", club, when);
    }

    private ManagedEvents managed(String owner, long ownerId, When when) {
        String condition = when == When.UPCOMING ? "e.ends_at > :now ORDER BY e.starts_at, e.id"
                : "e.ends_at <= :now ORDER BY e.starts_at DESC, e.id DESC";
        return new ManagedEvents(jdbc.sql("""
                        SELECT e.public_id, e.title, e.kind, e.status, e.starts_at, e.ends_at,
                               (SELECT p.public_id FROM event_photos ep JOIN photos p ON p.id = ep.photo_id
                                WHERE ep.event_id = e.id ORDER BY ep.position LIMIT 1) AS poster,
                               r.kind AS review_kind, r.status AS review_status
                        FROM events e
                        LEFT JOIN LATERAL (SELECT kind, status FROM event_revisions
                                           WHERE event_id = e.id ORDER BY id DESC LIMIT 1) r ON true
                        WHERE %s AND e.deleted_at IS NULL AND %s
                        LIMIT :limit
                        """.formatted(owner, condition))
                .param("owner", ownerId)
                .param("now", Timestamp.from(clock.instant()))
                .param("limit", MANAGED_LIMIT)
                .query((rs, n) -> {
                    UUID poster = rs.getObject("poster", UUID.class);
                    String reviewKind = rs.getString("review_kind");
                    return new ManagedEvent(rs.getObject("public_id", UUID.class), rs.getString("title"),
                            EventKind.valueOf(rs.getString("kind")), EventStatus.valueOf(rs.getString("status")),
                            EventStore.instant(rs, "starts_at"), EventStore.instant(rs, "ends_at"),
                            poster == null ? null : photoUrls.published(poster, PhotoKeys.Variant.THUMB),
                            reviewKind == null ? null : new ManagedReview(RevisionKind.valueOf(reviewKind),
                                    RevisionStatus.valueOf(rs.getString("review_status"))));
                })
                .list());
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
