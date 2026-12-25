package scene.event;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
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
            e.id, e.public_id, e.status, e.version, e.created_by_user_id, e.host_club_id, e.kind, e.kinds, e.title,
            e.starts_at, e.ends_at, e.region, e.place_name, e.address, e.paid, e.apply_method, e.onsite_also,
            e.external_url, e.description, e.eligibility, e.notes, e.instagram_url, e.lineup, e.external_closes_at,
            e.published_at, e.canceled_at, e.deleted_at, e.host_name, e.source_checked_on, e.price_note, e.time_known, e.source_details,
            e.weekly_days, e.weekly_until, e.last_ends_at
            """;

    private final JdbcClient jdbc;
    private final PhotoService photos;

    EventStore(JdbcClient jdbc, PhotoService photos) {
        this.jdbc = jdbc;
        this.photos = photos;
    }

    /** 행사 행 하나 (장르 · 포스터는 따로) */
    record Row(long id, UUID publicId, EventStatus status, int version, long createdBy, @Nullable Long hostClubId,
            List<EventKind> kinds, String title, EventFields fields, boolean paid, @Nullable String description,
            @Nullable String eligibility, @Nullable String notes, @Nullable String instagramUrl,
            @Nullable String lineup, @Nullable Instant externalClosesAt, @Nullable Instant publishedAt,
            @Nullable Instant canceledAt, boolean deleted, @Nullable CollectedSource source,
            @Nullable WeeklyClass weekly, Instant lastEndsAt) {

        /** 마지막 수업까지 다 끝났나 */
        boolean over(Instant now) {
            return !lastEndsAt.isAfter(now);
        }

        /** 앱 안 신청을 받을 수 있는 끝: 행사는 시작, 매주 하는 수업은 마지막 수업까지 */
        Instant applyUntil() {
            return weekly == null ? fields.startsAt() : lastEndsAt;
        }

        /** 서비스가 정리해 올린 행사인가 */
        boolean collected() {
            return source != null;
        }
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
                hostClub, kinds(rs), rs.getString("title"),
                new EventFields(instant(rs, "starts_at"), instant(rs, "ends_at"), Region.valueOf(rs.getString("region")),
                        rs.getString("place_name"), rs.getString("address"),
                        ApplyMethod.valueOf(rs.getString("apply_method")), rs.getBoolean("onsite_also"), externalUrl),
                rs.getBoolean("paid"), rs.getString("description"), rs.getString("eligibility"), rs.getString("notes"),
                rs.getString("instagram_url"), rs.getString("lineup"), nullableInstant(rs, "external_closes_at"),
                nullableInstant(rs, "published_at"), nullableInstant(rs, "canceled_at"), rs.getTimestamp("deleted_at") != null,
                source(rs), WeeklyClass.read(rs), instant(rs, "last_ends_at"));
    }

    static @Nullable CollectedSource source(ResultSet rs) throws SQLException {
        String hostName = rs.getString("host_name");
        return hostName == null ? null : new CollectedSource(hostName, rs.getObject("source_checked_on", LocalDate.class),
                rs.getString("price_note"), TimeKnown.valueOf(rs.getString("time_known")),
                CollectedDetails.read(rs.getString("source_details")));
    }

    static List<EventKind> kinds(ResultSet rs) throws SQLException {
        Array kinds = rs.getArray("kinds");
        if (kinds == null) {
            return List.of(OldEventKind.valueOf(rs.getString("kind")).now());
        }
        return Arrays.stream((String[]) kinds.getArray()).map(EventKind::valueOf).toList();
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

    /** 잠그지 않고 읽는다. 없거나 지웠으면 404 */
    Row find(UUID eventId) {
        return jdbc.sql("SELECT " + EVENT_COLUMNS + " FROM events e WHERE e.public_id = :event")
                .param("event", eventId)
                .query((rs, n) -> row(rs))
                .optional()
                .filter(r -> !r.deleted())
                .orElseThrow(() -> new SceneException(ErrorCode.EVENT_NOT_FOUND));
    }

    Row find(long eventId) {
        return jdbc.sql("SELECT " + EVENT_COLUMNS + " FROM events e WHERE e.id = :event")
                .param("event", eventId)
                .query((rs, n) -> row(rs))
                .single();
    }

    /**
     * 행사 행을 {@code FOR SHARE}로 (신청 · 본인 취소: 서로는 막지 않고 양식 저장 · 취소 · 지우기의 {@code FOR UPDATE}와 겹친다).
     * 없거나 지웠으면 404
     */
    Row lockShared(UUID eventId) {
        return jdbc.sql("SELECT " + EVENT_COLUMNS + " FROM events e WHERE e.public_id = :event FOR SHARE")
                .param("event", eventId)
                .query((rs, n) -> row(rs))
                .optional()
                .filter(r -> !r.deleted())
                .orElseThrow(() -> new SceneException(ErrorCode.EVENT_NOT_FOUND));
    }

    /** 편집 판만 올린다 (신청 양식 저장: 같은 판을 본 다른 운영진의 저장을 거부하게) */
    void touch(long eventId, Instant now) {
        jdbc.sql("UPDATE events SET version = version + 1, updated_at = :now WHERE id = :id")
                .param("now", Timestamp.from(now))
                .param("id", eventId)
                .update();
    }

    /** 내부 ID로 잠근다 (검수 처리: 회차에서 행사로) */
    Row lock(long eventId) {
        return jdbc.sql("SELECT " + EVENT_COLUMNS + " FROM events e WHERE e.id = :event FOR UPDATE")
                .param("event", eventId)
                .query((rs, n) -> row(rs))
                .single();
    }

    EventInput content(Row row) {
        return new EventInput(row.kinds(), row.title(), row.fields(), row.paid(), genres(row.id()),
                posters(row.id()).stream().map(Poster::publicId).toList(), row.description(), row.eligibility(),
                row.notes(), row.instagramUrl(), row.lineup(), row.externalClosesAt(), row.weekly(), row.source());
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
        return bindSource(jdbc.sql("""
                        INSERT INTO events (created_by_user_id, host_club_id, status, kind, kinds, title, starts_at, ends_at,
                                            region, place_name, address, paid, apply_method, onsite_also, external_url,
                                            description, eligibility, notes, instagram_url, lineup,
                                            external_closes_at, host_name, source_checked_on, price_note, time_known,
                                            source_details, weekly_days, weekly_until, published_at, created_at, updated_at)
                        VALUES (:createdBy, :hostClub, :status, :kind, string_to_array(:kinds, ','), :title, :startsAt, :endsAt,
                                :region, :placeName, :address, :paid, :applyMethod, :onsiteAlso, :externalUrl,
                                :description, :eligibility, :notes, :instagramUrl, :lineup,
                                :externalClosesAt, :hostName, :checkedOn, :priceNote, :timeKnown,
                                CAST(:details AS jsonb), string_to_array(:weeklyDays, ','), :weeklyUntil, :publishedAt, :now, :now)
                        RETURNING id, public_id
                        """), in.source())
                .param("createdBy", createdBy)
                .param("weeklyDays", in.weekly() == null ? null : in.weekly().codes())
                .param("weeklyUntil", in.weekly() == null ? null : in.weekly().until())
                .param("hostClub", hostClubId)
                .param("status", status.name())
                .param("kind", EventKind.old(in.kinds()).name())
                .param("kinds", in.kinds().stream().map(Enum::name).collect(Collectors.joining(",")))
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
                .param("externalClosesAt", timestamp(in.externalClosesAt()))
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
        JdbcClient.StatementSpec statement = bindSource(jdbc.sql("""
                        UPDATE events
                        SET %s kind = :kind, kinds = string_to_array(:kinds, ','), title = :title, paid = :paid, description = :description,
                            eligibility = :eligibility, notes = :notes, instagram_url = :instagramUrl, lineup = :lineup,
                            external_closes_at = :externalClosesAt, host_name = :hostName,
                            source_checked_on = :checkedOn, price_note = :priceNote, time_known = :timeKnown,
                            source_details = CAST(:details AS jsonb),
                            weekly_days = string_to_array(:weeklyDays, ','), weekly_until = :weeklyUntil,
                            status = :status, version = version + 1, updated_at = :now
                        WHERE id = :id
                        """.formatted(fieldColumns)), in.source())
                .param("weeklyDays", in.weekly() == null ? null : in.weekly().codes())
                .param("weeklyUntil", in.weekly() == null ? null : in.weekly().until())
                .param("kind", EventKind.old(in.kinds()).name())
                .param("kinds", in.kinds().stream().map(Enum::name).collect(Collectors.joining(",")))
                .param("title", in.title())
                .param("paid", in.paid())
                .param("description", in.description())
                .param("eligibility", in.eligibility())
                .param("notes", in.notes())
                .param("instagramUrl", in.instagramUrl())
                .param("lineup", in.lineup())
                .param("externalClosesAt", timestamp(in.externalClosesAt()))
                .param("status", status.name())
                .param("now", Timestamp.from(now))
                .param("id", eventId);
        if (fields != null) {
            statement = bindFields(statement, fields);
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
     * 새 사진은 붙이는 순간 공개 경로로 복사되므로 다른 검증을 모두 마친 뒤 부른다.
     * {@code filesNow}면 빠진 사진의 파일을 커밋 뒤 바로 지운다 (모은 행사: 권리자의 내림 요청)
     */
    void replacePosters(long eventId, long userId, List<UUID> posterIds, boolean filesNow) {
        Map<UUID, Long> attached = new HashMap<>();
        for (Poster poster : posters(eventId)) {
            attached.put(poster.publicId(), poster.id());
        }
        List<Long> ordered = new ArrayList<>();
        for (UUID posterId : posterIds) {
            Long existing = attached.remove(posterId);
            ordered.add(existing != null ? existing : photos.use(posterId, userId, PhotoPurpose.EVENT, null));
        }
        photos.discardEventPhotos(eventId, attached.values(), filesNow);
        jdbc.sql("DELETE FROM event_photos WHERE event_id = :event").param("event", eventId).update();
        for (int i = 0; i < ordered.size(); i++) {
            jdbc.sql("INSERT INTO event_photos (event_id, photo_id, position) VALUES (:event, :photo, :position)")
                    .param("event", eventId)
                    .param("photo", ordered.get(i))
                    .param("position", i)
                    .update();
        }
        if (!ordered.isEmpty()) {
            // 모은 행사: 붙인 적이 있다는 표시 (원본은 시트 반영만 안다)
            jdbc.sql("""
                            UPDATE events SET poster_source_md5 = '' WHERE id = :event AND host_name IS NOT NULL
                              AND poster_source_md5 IS NULL
                            """)
                    .param("event", eventId)
                    .update();
        }
    }

    /** 포스터 원본의 MD5. null: 붙인 적 없음 · 빈 글자: 붙인 적은 있지만 원본을 모름 */
    @Nullable String posterSource(long eventId) {
        return jdbc.sql("SELECT poster_source_md5 FROM events WHERE id = :event")
                .param("event", eventId)
                .query((rs, n) -> Optional.ofNullable(rs.getString(1)))
                .single()
                .orElse(null);
    }

    void posterSource(long eventId, @Nullable String md5) {
        jdbc.sql("UPDATE events SET poster_source_md5 = :md5 WHERE id = :event")
                .param("md5", md5)
                .param("event", eventId)
                .update();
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

    /** 승인된 행사의 검수 대기 수정본 */
    record Change(long id, int version, EventFields fields) {
    }

    static final String CHANGE_COLUMNS = """
            r.starts_at, r.ends_at, r.region, r.place_name, r.address, r.apply_method, r.onsite_also, r.external_url
            """;

    /** 수정본 8칸 (열 이름은 행사와 같다) */
    static EventFields changeFields(ResultSet rs) throws SQLException {
        return fields(rs, "");
    }

    /** 8칸을 {@code prefix}가 붙은 열 이름으로 읽는다 (한 질의에 행사 · 수정본을 함께 읽을 때) */
    static EventFields fields(ResultSet rs, String prefix) throws SQLException {
        return new EventFields(instant(rs, prefix + "starts_at"), instant(rs, prefix + "ends_at"),
                Region.valueOf(rs.getString(prefix + "region")), rs.getString(prefix + "place_name"),
                rs.getString(prefix + "address"), ApplyMethod.valueOf(rs.getString(prefix + "apply_method")),
                rs.getBoolean(prefix + "onsite_also"), rs.getString(prefix + "external_url"));
    }

    Optional<Change> pendingChange(long eventId) {
        return jdbc.sql("SELECT r.id, r.version, " + CHANGE_COLUMNS
                        + " FROM event_revisions r WHERE r.event_id = :event AND r.status = 'REVIEW' AND r.kind = 'CHANGE'")
                .param("event", eventId)
                .query((rs, n) -> new Change(rs.getLong("id"), rs.getInt("version"), changeFields(rs)))
                .optional();
    }

    /** 수정본 회차를 만든다. 회차 내부 ID */
    long insertChange(long eventId, long submittedBy, EventFields f, Instant now) {
        return bindFields(jdbc.sql("""
                        INSERT INTO event_revisions (event_id, kind, submitted_by_user_id, starts_at, ends_at, region,
                                                     place_name, address, apply_method, onsite_also, external_url,
                                                     created_at, updated_at)
                        VALUES (:event, 'CHANGE', :user, :startsAt, :endsAt, :region, :placeName, :address,
                                :applyMethod, :onsiteAlso, :externalUrl, :now, :now)
                        RETURNING id
                        """), f)
                .param("event", eventId)
                .param("user", submittedBy)
                .param("now", Timestamp.from(now))
                .query(Long.class)
                .single();
    }

    /** 대기 중인 수정본을 고친다: 판 +1, 낸 사람은 마지막으로 고친 사람 (관리자 알림은 다시 보내지 않음) */
    void updateChange(long revisionId, long submittedBy, EventFields f, Instant now) {
        bindFields(jdbc.sql("""
                        UPDATE event_revisions
                        SET starts_at = :startsAt, ends_at = :endsAt, region = :region, place_name = :placeName,
                            address = :address, apply_method = :applyMethod, onsite_also = :onsiteAlso,
                            external_url = :externalUrl, version = version + 1, submitted_by_user_id = :user,
                            updated_at = :now
                        WHERE id = :id AND status = 'REVIEW'
                        """), f)
                .param("user", submittedBy)
                .param("now", Timestamp.from(now))
                .param("id", revisionId)
                .update();
    }

    /** 검수 대기 회차를 닫는다 (수정본 되돌림 · 관리자 직접 수정 · 취소 · 지우기) */
    void withdrawPending(long eventId, Instant now) {
        jdbc.sql("""
                        UPDATE event_revisions SET status = 'WITHDRAWN', updated_at = :now
                        WHERE event_id = :event AND status = 'REVIEW'
                        """)
                .param("event", eventId)
                .param("now", Timestamp.from(now))
                .update();
    }

    /** 승인된 수정본의 8칸으로 공개본을 덮어쓴다 */
    void applyFields(long eventId, EventFields f, Instant now) {
        bindFields(jdbc.sql("""
                        UPDATE events
                        SET starts_at = :startsAt, ends_at = :endsAt, region = :region, place_name = :placeName,
                            address = :address, apply_method = :applyMethod, onsite_also = :onsiteAlso,
                            external_url = :externalUrl, version = version + 1, updated_at = :now
                        WHERE id = :id
                        """), f)
                .param("now", Timestamp.from(now))
                .param("id", eventId)
                .update();
    }

    void cancel(long eventId, Instant now) {
        jdbc.sql("""
                        UPDATE events SET status = 'CANCELED', canceled_at = :now, version = version + 1, updated_at = :now
                        WHERE id = :id
                        """)
                .param("now", Timestamp.from(now))
                .param("id", eventId)
                .update();
    }

    /** 지운 표시. 포스터는 공개 주소가 남지 않게 지운 사진으로 (행은 기록으로 남김). {@code filesNow}면 파일도 커밋 뒤 바로 */
    void delete(long eventId, Instant now, boolean filesNow) {
        photos.discardEventPhotos(eventId, posters(eventId).stream().map(Poster::id).toList(), filesNow);
        jdbc.sql("UPDATE events SET deleted_at = :now, version = version + 1, updated_at = :now WHERE id = :id")
                .param("now", Timestamp.from(now))
                .param("id", eventId)
                .update();
    }

    private static JdbcClient.StatementSpec bindSource(JdbcClient.StatementSpec statement,
            @Nullable CollectedSource source) {
        return statement
                .param("hostName", source == null ? null : source.hostName())
                .param("checkedOn", source == null ? null : source.checkedOn())
                .param("priceNote", source == null ? null : source.priceNote())
                .param("details", source == null ? null : CollectedDetails.write(source.details()))
                .param("timeKnown", (source == null ? TimeKnown.FULL : source.timeKnown()).name());
    }

    private static JdbcClient.StatementSpec bindFields(JdbcClient.StatementSpec statement, EventFields f) {
        return statement
                .param("startsAt", Timestamp.from(f.startsAt()))
                .param("endsAt", Timestamp.from(f.endsAt()))
                .param("region", f.region().name())
                .param("placeName", f.placeName())
                .param("address", f.address())
                .param("applyMethod", f.applyMethod().name())
                .param("onsiteAlso", f.onsiteAlso())
                .param("externalUrl", f.externalUrl());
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

    private static @Nullable Timestamp timestamp(@Nullable Instant at) {
        return at == null ? null : Timestamp.from(at);
    }

    static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column).toInstant();
    }

    static @Nullable Instant nullableInstant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
