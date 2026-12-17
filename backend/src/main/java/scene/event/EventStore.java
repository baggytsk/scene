package scene.event;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import scene.common.code.Genre;
import scene.common.code.Region;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.photo.PhotoPurpose;
import scene.photo.PhotoService;

/**
 * 행사 표 읽기 · 쓰기 (JDBC). 장르 · 포스터는 엔티티 없이 지우고 다시 넣는다:
 * JPA 컬렉션으로 바꾸면 flush가 INSERT를 DELETE보다 먼저 보내 같은 사진 · 같은 순서에서 유일 제약이 터진다.
 */
@Component
class EventStore {

    static final String EVENT_COLUMNS = """
            e.id, e.public_id, e.status, e.version, e.created_by_user_id, e.host_club_id, e.kind, e.title,
            e.starts_at, e.ends_at, e.region, e.place_name, e.address, e.paid, e.apply_method, e.onsite_also,
            e.external_url, e.description, e.eligibility, e.notes, e.instagram_url, e.lineup,
            e.published_at, e.canceled_at, e.deleted_at
            """;

    private final JdbcClient jdbc;
    private final PhotoService photos;

    EventStore(JdbcClient jdbc, PhotoService photos) {
        this.jdbc = jdbc;
        this.photos = photos;
    }

    /** 행사 행 하나 (장르 · 포스터는 따로) */
    record Row(long id, UUID publicId, EventStatus status, int version, long createdBy, @Nullable Long hostClubId,
            EventKind kind, String title, EventFields fields, boolean paid, @Nullable String description,
            @Nullable String eligibility, @Nullable String notes, @Nullable String instagramUrl,
            @Nullable String lineup, @Nullable Instant publishedAt, @Nullable Instant canceledAt, boolean deleted) {
    }

    /** 잠근 행사 + 지금 내용 (고치기 비교용) */
    record Locked(Row row, EventInput content) {
    }

    static Row row(ResultSet rs) throws SQLException {
        String externalUrl = rs.getString("external_url");
        long hostClubId = rs.getLong("host_club_id");
        Long hostClub = rs.wasNull() ? null : hostClubId;
        return new Row(rs.getLong("id"), rs.getObject("public_id", UUID.class),
                EventStatus.valueOf(rs.getString("status")), rs.getInt("version"), rs.getLong("created_by_user_id"),
                hostClub, EventKind.valueOf(rs.getString("kind")), rs.getString("title"),
                new EventFields(instant(rs, "starts_at"), instant(rs, "ends_at"), Region.valueOf(rs.getString("region")),
                        rs.getString("place_name"), rs.getString("address"),
                        ApplyMethod.valueOf(rs.getString("apply_method")), rs.getBoolean("onsite_also"), externalUrl),
                rs.getBoolean("paid"), rs.getString("description"), rs.getString("eligibility"), rs.getString("notes"),
                rs.getString("instagram_url"), rs.getString("lineup"), nullableInstant(rs, "published_at"),
                nullableInstant(rs, "canceled_at"), rs.getTimestamp("deleted_at") != null);
    }

    /** 행사 행을 잠근다 (고치기 · 승인 · 반려 · 취소 · 지우기가 모두 먼저 잡는다). 없거나 지웠으면 404 */
    Locked lock(UUID eventId) {
        Row row = jdbc.sql("SELECT " + EVENT_COLUMNS + " FROM events e WHERE e.public_id = :event FOR UPDATE")
                .param("event", eventId)
                .query((rs, n) -> row(rs))
                .optional()
                .filter(r -> !r.deleted())
                .orElseThrow(() -> new SceneException(ErrorCode.EVENT_NOT_FOUND));
        return new Locked(row, content(row));
    }

    /** 내부 ID로 잠근다 (검수 처리: 회차에서 행사로) */
    Row lock(long eventId) {
        return jdbc.sql("SELECT " + EVENT_COLUMNS + " FROM events e WHERE e.id = :event FOR UPDATE")
                .param("event", eventId)
                .query((rs, n) -> row(rs))
                .single();
    }

    private EventInput content(Row row) {
        return new EventInput(row.kind(), row.title(), row.fields(), row.paid(), genres(row.id()),
                posters(row.id()).stream().map(Poster::publicId).toList(), row.description(), row.eligibility(),
                row.notes(), row.instagramUrl(), row.lineup());
    }

    List<Genre> genres(long eventId) {
        return jdbc.sql("SELECT genre FROM event_genres WHERE event_id = :event ORDER BY genre")
                .param("event", eventId)
                .query((rs, n) -> Genre.valueOf(rs.getString("genre")))
                .list();
    }

    /** 붙은 포스터 (순서대로) */
    record Poster(long id, UUID publicId) {
    }

    List<Poster> posters(long eventId) {
        return jdbc.sql("""
                        SELECT p.id, p.public_id FROM event_photos ep JOIN photos p ON p.id = ep.photo_id
                        WHERE ep.event_id = :event ORDER BY ep.position
                        """)
                .param("event", eventId)
                .query((rs, n) -> new Poster(rs.getLong("id"), rs.getObject("public_id", UUID.class)))
                .list();
    }

    /** 행사 장르 · 포스터를 한 번에 (목록 · 상세) */
    Map<Long, List<Genre>> genres(Collection<Long> eventIds) {
        Map<Long, List<Genre>> result = new HashMap<>();
        if (!eventIds.isEmpty()) {
            jdbc.sql("SELECT event_id, genre FROM event_genres WHERE event_id IN (:ids) ORDER BY genre")
                    .param("ids", eventIds)
                    .query((rs, n) -> result.computeIfAbsent(rs.getLong("event_id"), k -> new ArrayList<>())
                            .add(Genre.valueOf(rs.getString("genre"))))
                    .list();
        }
        return result;
    }

    /**
     * 동아리 명의로 만들 수 있는지 (트랜잭션 안에서): 동아리 행 {@code FOR SHARE} → 내 활동 멤버십 {@code FOR SHARE} +
     * 소유자 · {@code CLUB_MANAGE}. 동아리 내부 ID를 돌려준다. 없거나 지운 동아리 404, 권한 없음 403
     */
    long lockHostClub(UUID clubId, long userId) {
        long club = jdbc.sql("SELECT id FROM clubs WHERE public_id = :club AND deleted_at IS NULL FOR SHARE")
                .param("club", clubId)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
        boolean permitted = jdbc.sql("""
                        SELECT c.owner_user_id = m.user_id
                               OR EXISTS (SELECT 1 FROM club_role_permissions p
                                          WHERE p.role_id = m.role_id AND p.permission = 'CLUB_MANAGE')
                        FROM club_memberships m
                        JOIN users u ON u.id = m.user_id AND u.status = 'ACTIVE'
                        JOIN clubs c ON c.id = m.club_id
                        WHERE m.club_id = :club AND m.user_id = :user AND m.status = 'ACTIVE'
                        FOR SHARE OF m
                        """)
                .param("club", club)
                .param("user", userId)
                .query(Boolean.class)
                .optional()
                .orElse(false);
        if (!permitted) {
            throw new SceneException(ErrorCode.FORBIDDEN);
        }
        return club;
    }

    /** 새 행사. 내부 ID · 공개 ID */
    record Created(long id, UUID publicId) {
    }

    Created insert(long createdBy, @Nullable Long hostClubId, EventStatus status, EventInput in, Instant now) {
        EventFields f = in.fields();
        return jdbc.sql("""
                        INSERT INTO events (created_by_user_id, host_club_id, status, kind, title, starts_at, ends_at,
                                            region, place_name, address, paid, apply_method, onsite_also, external_url,
                                            description, eligibility, notes, instagram_url, lineup, published_at,
                                            created_at, updated_at)
                        VALUES (:createdBy, :hostClub, :status, :kind, :title, :startsAt, :endsAt,
                                :region, :placeName, :address, :paid, :applyMethod, :onsiteAlso, :externalUrl,
                                :description, :eligibility, :notes, :instagramUrl, :lineup, :publishedAt, :now, :now)
                        RETURNING id, public_id
                        """)
                .param("createdBy", createdBy)
                .param("hostClub", hostClubId)
                .param("status", status.name())
                .param("kind", in.kind().name())
                .param("title", in.title())
                .param("startsAt", Timestamp.from(f.startsAt()))
                .param("endsAt", Timestamp.from(f.endsAt()))
                .param("region", f.region().name())
                .param("placeName", f.placeName())
                .param("address", f.address())
                .param("paid", in.paid())
                .param("applyMethod", f.applyMethod().name())
                .param("onsiteAlso", f.onsiteAlso())
                .param("externalUrl", f.externalUrl())
                .param("description", in.description())
                .param("eligibility", in.eligibility())
                .param("notes", in.notes())
                .param("instagramUrl", in.instagramUrl())
                .param("lineup", in.lineup())
                .param("publishedAt", status == EventStatus.PUBLISHED ? Timestamp.from(now) : null)
                .param("now", Timestamp.from(now))
                .query((rs, n) -> new Created(rs.getLong("id"), rs.getObject("public_id", UUID.class)))
                .single();
    }

    /**
     * 행사 칸을 고치고 편집 판을 올린다. {@code fields}가 비면 검수 대상 8칸은 그대로 둔다 (승인된 행사의 나머지 칸만 고칠 때)
     */
    void update(long eventId, EventInput in, @Nullable EventFields fields, EventStatus status, Instant now) {
        String fieldColumns = fields == null ? "" : """
                starts_at = :startsAt, ends_at = :endsAt, region = :region, place_name = :placeName,
                address = :address, apply_method = :applyMethod, onsite_also = :onsiteAlso, external_url = :externalUrl,
                """;
        JdbcClient.StatementSpec statement = jdbc.sql("""
                        UPDATE events
                        SET %s kind = :kind, title = :title, paid = :paid, description = :description,
                            eligibility = :eligibility, notes = :notes, instagram_url = :instagramUrl, lineup = :lineup,
                            status = :status, version = version + 1, updated_at = :now
                        WHERE id = :id
                        """.formatted(fieldColumns))
                .param("kind", in.kind().name())
                .param("title", in.title())
                .param("paid", in.paid())
                .param("description", in.description())
                .param("eligibility", in.eligibility())
                .param("notes", in.notes())
                .param("instagramUrl", in.instagramUrl())
                .param("lineup", in.lineup())
                .param("status", status.name())
                .param("now", Timestamp.from(now))
                .param("id", eventId);
        if (fields != null) {
            statement = statement
                    .param("startsAt", Timestamp.from(fields.startsAt()))
                    .param("endsAt", Timestamp.from(fields.endsAt()))
                    .param("region", fields.region().name())
                    .param("placeName", fields.placeName())
                    .param("address", fields.address())
                    .param("applyMethod", fields.applyMethod().name())
                    .param("onsiteAlso", fields.onsiteAlso())
                    .param("externalUrl", fields.externalUrl());
        }
        statement.update();
    }

    /** 장르를 지우고 다시 넣는다 */
    void replaceGenres(long eventId, List<Genre> genres) {
        jdbc.sql("DELETE FROM event_genres WHERE event_id = :event").param("event", eventId).update();
        for (Genre genre : genres) {
            jdbc.sql("INSERT INTO event_genres (event_id, genre) VALUES (:event, :genre)")
                    .param("event", eventId)
                    .param("genre", genre.name())
                    .update();
        }
    }

    /**
     * 포스터를 요청 순서대로 둔다. 이미 이 행사에 붙은 사진은 그대로, 새 사진은 내가 올린 {@code EVENT} 사진만 붙이고
     * (아니면 400 {@code PHOTO_NOT_USABLE}), 빠진 사진은 지운 표시. 행은 지우고 다시 넣는다.
     * 새 사진은 붙이는 순간 공개 경로로 복사되므로 다른 검증을 모두 마친 뒤 부른다
     */
    void replacePosters(long eventId, long userId, List<UUID> posterIds) {
        Map<UUID, Long> attached = new HashMap<>();
        for (Poster poster : posters(eventId)) {
            attached.put(poster.publicId(), poster.id());
        }
        List<Long> ordered = new ArrayList<>();
        for (UUID posterId : posterIds) {
            Long existing = attached.remove(posterId);
            ordered.add(existing != null ? existing : photos.use(posterId, userId, PhotoPurpose.EVENT, null));
        }
        photos.discardEventPhotos(eventId, attached.values());
        jdbc.sql("DELETE FROM event_photos WHERE event_id = :event").param("event", eventId).update();
        for (int i = 0; i < ordered.size(); i++) {
            jdbc.sql("INSERT INTO event_photos (event_id, photo_id, position) VALUES (:event, :photo, :position)")
                    .param("event", eventId)
                    .param("photo", ordered.get(i))
                    .param("position", i)
                    .update();
        }
    }

    /** 새 행사 검수 회차 (검수 기록만). 회차 내부 ID */
    long insertNewRevision(long eventId, long submittedBy, Instant now) {
        return jdbc.sql("""
                        INSERT INTO event_revisions (event_id, kind, submitted_by_user_id, created_at, updated_at)
                        VALUES (:event, 'NEW', :user, :now, :now)
                        RETURNING id
                        """)
                .param("event", eventId)
                .param("user", submittedBy)
                .param("now", Timestamp.from(now))
                .query(Long.class)
                .single();
    }

    /** 검수 대기 회차의 판을 올린다 (서비스 관리자가 본 내용과 달라짐). 낸 사람은 마지막으로 고친 사람 */
    void bumpPendingRevision(long eventId, long userId, Instant now) {
        jdbc.sql("""
                        UPDATE event_revisions SET version = version + 1, submitted_by_user_id = :user, updated_at = :now
                        WHERE event_id = :event AND status = 'REVIEW'
                        """)
                .param("event", eventId)
                .param("user", userId)
                .param("now", Timestamp.from(now))
                .update();
    }

    /** 검수 요청을 받을 서비스 관리자 (활동 회원, 낸 사람 빼고) */
    List<Long> serviceAdminsExcept(long userId) {
        return jdbc.sql("""
                        SELECT a.user_id FROM service_admins a JOIN users u ON u.id = a.user_id
                        WHERE u.status = 'ACTIVE' AND a.user_id <> :user
                        """)
                .param("user", userId)
                .query(Long.class)
                .list();
    }

    /** 이 중 활동 회원 (중복 · {@code except} 빼고) */
    List<Long> activeUsers(Collection<Long> userIds, long except) {
        return jdbc.sql("SELECT id FROM users WHERE id IN (:ids) AND id <> :except AND status = 'ACTIVE'")
                .param("ids", userIds)
                .param("except", except)
                .query(Long.class)
                .list();
    }

    static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column).toInstant();
    }

    static @Nullable Instant nullableInstant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
