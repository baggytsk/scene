package scene.event;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.block.UserBlocks;
import scene.club.ClubPermission;
import scene.club.NoClubPermission;
import scene.club.RequiresClubPermission;
import scene.common.code.Genre;
import scene.common.code.Region;
import scene.common.code.SearchWords;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.SceneAuthentication;
import scene.common.sql.Like;
import scene.common.time.SceneTime;
import scene.common.web.ShareLinks;
import scene.photo.PhotoKeys;
import scene.photo.PhotoUrls;
import scene.user.ProfileText;

/** 행사 상세. 공개 행사는 누구나, 검수 대기 · 반려 행사는 행사 관리자 · 서비스 관리자만 (아니면 없는 것처럼 404) */
@Service
public class EventQueryService {

    private final JdbcClient jdbc;
    private final EventStore store;
    private final EventAccess access;
    private final PhotoUrls photoUrls;
    private final EventApplicationService applications;
    private final ShareLinks shareLinks;
    private final Clock clock;

    /** 한 사람 · 한 동아리의 행사는 수십 개라 커서 없이 */
    static final int MANAGED_LIMIT = 50;

    EventQueryService(JdbcClient jdbc, EventStore store, EventAccess access, PhotoUrls photoUrls,
            EventApplicationService applications, ShareLinks shareLinks, Clock clock) {
        this.jdbc = jdbc;
        this.store = store;
        this.access = access;
        this.photoUrls = photoUrls;
        this.applications = applications;
        this.shareLinks = shareLinks;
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
        return new EventDetail(row.publicId(), row.status(), EventKind.old(row.kinds()), row.kinds(), row.title(), f.startsAt(), f.endsAt(),
                f.region(), f.placeName(), f.address(), row.paid(), f.applyMethod(), f.onsiteAlso(), f.externalUrl(),
                store.genres(row.id()), posters, row.description(), row.eligibility(), row.notes(), row.instagramUrl(),
                row.lineup(), row.externalClosesAt(), host(row), row.publishedAt(), row.canceledAt(), likeCount(row.id()),
                commentCount(row.id(), user == null ? 0L : user.userId()), user != null && liked(row.id(), user.userId()),
                applications.applyInfo(row, user == null ? null : user.userId(), manageable), manage,
                shareLinks.event(row.publicId()), EventDetail.Source.of(row.source(), row.instagramUrl(), f.externalUrl()),
                row.weekly(), row.lastEndsAt(), user != null && scrapped(row.id(), user.userId()),
                user != null && f.applyMethod() == ApplyMethod.EXTERNAL && appliedMark(row.id(), user.userId()), oneDay(row));
    }

    private boolean oneDay(EventStore.Row row) {
        Instant now = clock.instant();
        CollectedSource source = row.source();
        boolean closed = source != null && source.details() != null && source.details().closed()
                || row.fields().applyMethod() == ApplyMethod.EXTERNAL && row.externalClosesAt() != null
                        && !now.isBefore(row.externalClosesAt());
        return !closed && row.status() == EventStatus.PUBLISHED && !row.over(now)
                && OneDayClass.offered(row.kinds(), source, SceneTime.date(now), row.notes(), row.description());
    }

    private long likeCount(long eventId) {
        return jdbc.sql("SELECT count(*) FROM event_likes WHERE event_id = :event")
                .param("event", eventId)
                .query(Long.class)
                .single();
    }

    /** 내가 차단한 사람의 댓글은 뺀다 (비로그인은 0) */
    private long commentCount(long eventId, long viewer) {
        return jdbc.sql("SELECT count(*) FROM event_comments WHERE event_id = :event AND deleted_at IS NULL AND NOT "
                        + UserBlocks.blockedByViewer("author_user_id"))
                .param("event", eventId)
                .param("viewer", viewer)
                .query(Long.class)
                .single();
    }

    private boolean liked(long eventId, long userId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM event_likes WHERE event_id = :event AND user_id = :user)")
                .param("event", eventId)
                .param("user", userId)
                .query(Boolean.class)
                .single();
    }

    private boolean scrapped(long eventId, long userId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM event_scraps WHERE event_id = :event AND user_id = :user)")
                .param("event", eventId)
                .param("user", userId)
                .query(Boolean.class)
                .single();
    }

    private boolean appliedMark(long eventId, long userId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM event_applied_marks WHERE event_id = :event AND user_id = :user)")
                .param("event", eventId)
                .param("user", userId)
                .query(Boolean.class)
                .single();
    }

    // ── 목록 · 캘린더 (FN-69 · FN-26) ──

    /** 한 번에 고를 수 있는 기간 (월간 6주 칸) */
    static final int MAX_WINDOW_DAYS = 42;
    /** 정상이면 닿지 않는 안전 칸 */
    static final int LIST_LIMIT = 300;

    /**
     * 목록 카드.
     *
     * @param closesAt    신청 마감. 앱 신청은 {@code min(운영진 마감, 행사 시작)}(종류가 있을 때, 매주 하는 수업은 운영진 마감만), 외부 신청은 적힌 마감. 모르면 비움
     * @param applyClosed 신청 마감이 지났다
     * @param oneDay      하루만 들을 수 있는 수업 ({@link OneDayClass}). 신청할 수 없으면 거짓
     * @param minPrice    앱 신청의 가장 싼 종류 가격 ({@code maxPrice}는 가장 비싼 것). 종류가 없으면 비움
     */
    public record EventCard(UUID eventId, EventStatus status, OldEventKind kind, List<EventKind> kinds, String title, Instant startsAt,
            Instant endsAt, Region region, String placeName, boolean paid, List<Genre> genres,
            @Nullable String posterThumbnailUrl, EventDetail.Host host,
            EventDetail.@Nullable Source source, ApplyMethod applyMethod, @Nullable Instant closesAt,
            boolean applyClosed, @Nullable Integer minPrice, @Nullable Integer maxPrice, @Nullable WeeklyClass weekly, boolean oneDay) {
    }

    /**
     * @param truncated 300개를 넘어 잘렸다 (앱: 기간을 좁혀 다시)
     * @param nextDate  다음 창을 부를 서울 날짜: {@code to} 뒤에 시작하는 첫 행사의 시작일(같은 필터), 없으면 비움.
     *                  잘렸으면 마지막 항목의 시작일
     * @param total     {@code from}부터 앞으로의 행사 수 (같은 필터, {@code to}에서 끊지 않음)
     */
    public record EventList(List<EventCard> items, boolean truncated, @Nullable LocalDate nextDate, int total) {
    }

    /** 고른 것이 없으면 모두. 같은 칸끼리는 '또는', 다른 칸은 '그리고' */
    public record Filter(List<EventKind> kinds, List<Genre> genres, List<Region> regions) {
    }

    /** @param truncated 100개를 넘어 잘렸다 (앱: 검색어를 더 자세히) */
    public record EventSearch(List<EventCard> items, boolean truncated) {
    }

    /** 공개 행사 (질의에 글자 그대로 있어야 부분 인덱스 events_public_idx를 쓴다) */
    private static final String PUBLIC = "e.deleted_at IS NULL AND e.status IN ('PUBLISHED', 'CANCELED')";

    /** 신청 마감 ({@link EventCard#closesAt}) */
    private static final String CLOSES_AT = """
            (CASE e.apply_method
                WHEN 'EXTERNAL' THEN e.external_closes_at
                WHEN 'IN_APP' THEN CASE WHEN EXISTS (SELECT 1 FROM event_ticket_types k WHERE k.event_id = e.id AND k.deleted_at IS NULL)
                    THEN LEAST(CASE WHEN e.weekly_days IS NULL THEN e.starts_at END,
                        (SELECT f.closes_at FROM event_application_forms f WHERE f.event_id = e.id)) END
            END)""";

    /** 날짜순. 같은 날에는 신청 마감이 지난 행사가 뒤로 간다. 끝난 행사와 현장에서 살 수 있는 행사는 그대로 둔다 */
    private static final String BY_DATE = " ORDER BY (e.starts_at AT TIME ZONE 'Asia/Seoul')::date, (e.last_ends_at > :now"
            + " AND NOT e.onsite_also AND (COALESCE((e.source_details ->> 'closed')::boolean, false) OR COALESCE(" + CLOSES_AT + " <= :now, false))),"
            + " e.starts_at, e.id";

    private static final String PUBLIC_FILTER = PUBLIC + """

              AND (:anyKind OR e.kinds && string_to_array(:kinds, ','))
              AND (:anyRegion OR e.region IN (:regions))
              AND (:anyGenre OR EXISTS (SELECT 1 FROM event_genres g WHERE g.event_id = e.id AND g.genre IN (:genres, 'ALL')))
            """;

    private static final String CARD_COLUMNS = """
            SELECT e.id, e.public_id, e.status, e.kind, e.kinds, e.title, e.starts_at, e.ends_at, e.region,
                   e.place_name, e.paid, c.public_id AS club_public_id, c.name AS club_name,
                   u.nickname AS creator_nickname, e.host_name, e.source_checked_on, e.price_note, e.time_known, e.source_details,
                   e.instagram_url, e.external_url, e.apply_method, e.weekly_days, e.weekly_until, e.last_ends_at,
                   CASE WHEN e.host_name IS NOT NULL AND e.kinds && '{CLASS,WORKSHOP}' THEN concat_ws(E'\\n', e.notes, e.description) END AS class_text,
                   """ + CLOSES_AT + """
                    AS closes_at,
                   t.min_price, t.max_price,
                   (SELECT p.public_id FROM event_photos ep JOIN photos p ON p.id = ep.photo_id
                    WHERE ep.event_id = e.id ORDER BY ep.position LIMIT 1) AS poster
            FROM events e
            LEFT JOIN clubs c ON c.id = e.host_club_id
            LEFT JOIN users u ON u.id = e.created_by_user_id AND e.host_club_id IS NULL
                             AND u.status IN ('ACTIVE', 'SUSPENDED')
            LEFT JOIN LATERAL (SELECT min(tt.price) AS min_price, max(tt.price) AS max_price
                               FROM event_ticket_types tt
                               WHERE tt.event_id = e.id AND tt.deleted_at IS NULL
                                 AND e.apply_method = 'IN_APP') t ON true
            """;

    /**
     * 서울 날짜 {@code [from, to)}와 겹치는 공개 · 취소 행사, {@link #BY_DATE}. 매주 하는 수업은 첫 수업과 마지막 수업 사이면 나온다.
     * 그 밖에는 행사 길이가 7일까지라 {@code from − 7일} 전에 시작한 행사는 볼 필요가 없다 (V17 events_length_check)
     */
    @Transactional(readOnly = true)
    public EventList list(LocalDate from, LocalDate to, Filter filter) {
        if (!to.isAfter(from) || ChronoUnit.DAYS.between(from, to) > MAX_WINDOW_DAYS) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        Instant start = SceneTime.startOf(from);
        Instant end = SceneTime.startOf(to);
        // 오늘부터 보면 오늘 끝난 행사는 뺀다. 지난날부터 보는 달력에는 남는다
        Instant now = clock.instant();
        Instant ended = start.isBefore(now) && !from.isBefore(SceneTime.date(now)) ? now : start;
        List<EventCard> rows = cards(filtered(jdbc.sql(CARD_COLUMNS + "WHERE " + PUBLIC_FILTER + """
                          AND (e.starts_at >= :earliest OR e.weekly_days IS NOT NULL) AND e.starts_at < :to AND e.last_ends_at > :from
                        """ + BY_DATE + " LIMIT :limit"), filter)
                .param("earliest", Timestamp.from(start.minus(EventService.MAX_LENGTH)))
                .param("from", Timestamp.from(ended))
                .param("to", Timestamp.from(end))
                .param("limit", LIST_LIMIT + 1));
        boolean truncated = rows.size() > LIST_LIMIT;
        List<EventCard> items = truncated ? rows.subList(0, LIST_LIMIT) : rows;
        LocalDate nextDate = truncated ? SceneTime.date(items.getLast().startsAt())
                : filtered(jdbc.sql("SELECT min(e.starts_at) FROM events e WHERE " + PUBLIC_FILTER
                                + " AND e.starts_at >= :to"), filter)
                        .param("to", Timestamp.from(end))
                        .query((rs, n) -> EventStore.nullableInstant(rs, "min"))
                        .optional()
                        .map(SceneTime::date)
                        .orElse(null);
        int total = filtered(jdbc.sql("SELECT count(*) FROM events e WHERE " + PUBLIC_FILTER
                        + " AND (e.starts_at >= :earliest OR e.weekly_days IS NOT NULL) AND e.last_ends_at > :from"), filter)
                .param("earliest", Timestamp.from(start.minus(EventService.MAX_LENGTH)))
                .param("from", Timestamp.from(ended))
                .query(Integer.class)
                .single();
        return new EventList(items, truncated, nextDate, total);
    }

    static final int SEARCH_LIMIT = 100;

    /** 끝난 공개 행사, 최근에 끝난 순 100개까지. 취소된 행사는 뺀다 */
    @Transactional(readOnly = true)
    public EventSearch past(Filter filter) {
        List<EventCard> rows = cards(filtered(jdbc.sql(CARD_COLUMNS + "WHERE " + PUBLIC_FILTER
                        + " AND e.status = 'PUBLISHED' AND e.last_ends_at <= :now"
                        + " ORDER BY e.last_ends_at DESC, e.id DESC LIMIT :limit"), filter)
                .param("limit", SEARCH_LIMIT + 1));
        boolean truncated = rows.size() > SEARCH_LIMIT;
        return new EventSearch(truncated ? rows.subList(0, SEARCH_LIMIT) : rows, truncated);
    }

    /** 낱말 하나가 글자나 이름표(지역 · 형태 · 장르)에 맞는다. #은 낱말 번호 */
    private static final String WORD_MATCHES = """
             AND (concat_ws(' ', e.title, e.place_name, e.address, c.name, e.host_name) ILIKE :word#
                  OR e.region = ANY (string_to_array(:region#, ','))
                  OR e.kinds && string_to_array(:kinds#, ',')
                  OR EXISTS (SELECT 1 FROM event_genres g WHERE g.event_id = e.id AND g.genre = ANY (string_to_array(:genres#, ','))))
            """;

    /** 아직 안 끝난 공개 · 취소 행사에서 찾기, 시작순. {@code q}는 비어 있지 않다 */
    @Transactional(readOnly = true)
    public EventSearch search(String q) {
        String text = ProfileText.clean(q);
        if (text == null) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        StringBuilder matches = new StringBuilder();
        Map<String, Object> params = new HashMap<>();
        for (String word : SearchWords.of(text)) {
            String n = String.valueOf(params.size());
            matches.append(WORD_MATCHES.replace("#", n));
            params.put("word" + n, Like.contains(word));
            params.put("region" + n, SearchWords.codes(word, Region.values(), Region::label));
            params.put("kinds" + n, SearchWords.codes(word, EventKind.values(), EventKind::label));
            params.put("genres" + n, SearchWords.eventGenres(word));
        }
        List<EventCard> rows = cards(jdbc.sql(CARD_COLUMNS + "WHERE " + PUBLIC + " AND e.last_ends_at > :now\n"
                        + matches + BY_DATE + " LIMIT :limit")
                .params(params)
                .param("now", Timestamp.from(clock.instant()))
                .param("limit", SEARCH_LIMIT + 1));
        boolean truncated = rows.size() > SEARCH_LIMIT;
        return new EventSearch(truncated ? rows.subList(0, SEARCH_LIMIT) : rows, truncated);
    }

    /** 정상이면 닿지 않는 안전 칸 */
    static final int SAVED_LIMIT = 300;

    /** 내가 스크랩한 공개 · 취소 행사. 나만 본다 */
    @Transactional(readOnly = true)
    public EventSearch scraps(long userId, When when) {
        return saved("JOIN event_scraps s ON s.event_id = e.id AND s.user_id = :user\n", userId, when);
    }

    /** '내가 신청했어요'로 표시한 공개 · 취소 행사. 그 뒤 앱 신청으로 바뀐 행사는 실제 신청만 보므로 뺀다. 나만 본다 */
    @Transactional(readOnly = true)
    public EventSearch appliedMarks(long userId, When when) {
        return saved("JOIN event_applied_marks s ON s.event_id = e.id AND s.user_id = :user AND e.apply_method = 'EXTERNAL'\n",
                userId, when);
    }

    private EventSearch saved(String join, long userId, When when) {
        List<EventCard> rows = cards(jdbc.sql(CARD_COLUMNS + join + "WHERE " + PUBLIC
                        + (when == When.UPCOMING ? " AND e.last_ends_at > :now ORDER BY e.starts_at, e.id"
                                : " AND e.last_ends_at <= :now ORDER BY e.starts_at DESC, e.id DESC") + " LIMIT :limit")
                .param("user", userId)
                .param("now", Timestamp.from(clock.instant()))
                .param("limit", SAVED_LIMIT + 1));
        boolean truncated = rows.size() > SAVED_LIMIT;
        return new EventSearch(truncated ? rows.subList(0, SAVED_LIMIT) : rows, truncated);
    }

    private List<EventCard> cards(JdbcClient.StatementSpec spec) {
        record Card(long id, EventCard card) {
        }
        Instant now = clock.instant();
        List<Card> rows = spec.query((rs, n) -> {
            Instant closesAt = EventStore.nullableInstant(rs, "closes_at");
            UUID poster = rs.getObject("poster", UUID.class);
            UUID club = rs.getObject("club_public_id", UUID.class);
            CollectedSource whole = EventStore.source(rs);
            CollectedSource source = whole == null || whole.details() == null ? whole : whole.details(whole.details().card());
            boolean closedNote = source != null && source.details() != null && source.details().closed();
            List<EventKind> kinds = EventStore.kinds(rs);
            EventDetail.Host host = club != null
                    ? new EventDetail.Host(new EventDetail.HostClub(club, rs.getString("club_name")), null)
                    : new EventDetail.Host(null, source != null ? source.hostName() : rs.getString("creator_nickname"));
            boolean closed = closedNote || closesAt != null && !now.isBefore(closesAt);
            EventStatus status = EventStatus.valueOf(rs.getString("status"));
            boolean oneDay = !closed && status == EventStatus.PUBLISHED && EventStore.instant(rs, "last_ends_at").isAfter(now)
                    && OneDayClass.offered(kinds, whole, SceneTime.date(now), rs.getString("class_text"));
            return new Card(rs.getLong("id"), new EventCard(rs.getObject("public_id", UUID.class),
                    status, EventKind.old(kinds), kinds,
                    rs.getString("title"), EventStore.instant(rs, "starts_at"),
                    EventStore.instant(rs, "ends_at"), Region.valueOf(rs.getString("region")),
                    rs.getString("place_name"), rs.getBoolean("paid"), List.of(),
                    poster == null ? null : photoUrls.published(poster, PhotoKeys.Variant.THUMB), host,
                    EventDetail.Source.of(source, rs.getString("instagram_url"), rs.getString("external_url")),
                    ApplyMethod.valueOf(rs.getString("apply_method")), closesAt,
                    closed, rs.getObject("min_price", Integer.class),
                    rs.getObject("max_price", Integer.class), WeeklyClass.read(rs), oneDay));
        }).list();
        Map<Long, List<Genre>> genres = store.genres(rows.stream().map(Card::id).toList());
        return rows.stream()
                .map(c -> {
                    EventCard e = c.card();
                    return new EventCard(e.eventId(), e.status(), e.kind(), e.kinds(), e.title(), e.startsAt(), e.endsAt(),
                            e.region(), e.placeName(), e.paid(), genres.getOrDefault(c.id(), List.of()),
                            e.posterThumbnailUrl(), e.host(), e.source(), e.applyMethod(), e.closesAt(),
                            e.applyClosed(), e.minPrice(), e.maxPrice(), e.weekly(), e.oneDay());
                })
                .toList();
    }

    private JdbcClient.StatementSpec filtered(JdbcClient.StatementSpec spec, Filter filter) {
        return spec.param("now", Timestamp.from(clock.instant()))
                .param("anyKind", filter.kinds().isEmpty())
                .param("kinds", String.join(",", names(filter.kinds())))
                .param("anyRegion", filter.regions().isEmpty())
                .param("regions", names(filter.regions()))
                .param("anyGenre", filter.genres().isEmpty())
                .param("genres", names(filter.genres()));
    }

    /** 비어 있는 IN 목록은 SQL이 깨지므로 자리 값을 넣는다 ('모두' 칸이 켜져 있어 쓰이지 않는다) */
    private static List<String> names(List<? extends Enum<?>> values) {
        return values.isEmpty() ? List.of("") : values.stream().map(Enum::name).toList();
    }

    public enum When {
        /** 아직 안 끝난 행사, 시작순 */
        UPCOMING,
        /** 끝난 행사, 시작 역순 */
        PAST
    }

    /** 관리 목록 항목 (내가 연 행사 · 동아리 행사). 모든 상태, 지운 행사는 빠짐 */
    public record ManagedEvent(UUID eventId, String title, OldEventKind kind, EventStatus status, Instant startsAt,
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
        return managed("e.created_by_user_id = :owner AND e.host_club_id IS NULL AND e.host_name IS NULL", user.userId(), when);
    }

    /**
     * @param personal 내가 연 개인 행사가 있는가
     * @param clubIds  내가 관리하는 동아리 중 동아리 명의 행사가 있는 곳
     */
    public record ManagedPresence(boolean personal, List<UUID> clubIds) {
    }

    /** 지운 행사만 빼고 있는지 본다 */
    @NoEventManager("내가 관리하는 행사가 있는지만")
    @Transactional(readOnly = true)
    public ManagedPresence managedPresence(long userId) {
        boolean personal = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM events e
                                       WHERE e.created_by_user_id = :user AND e.host_club_id IS NULL
                                         AND e.host_name IS NULL AND e.deleted_at IS NULL)
                        """)
                .param("user", userId)
                .query(Boolean.class)
                .single();
        List<UUID> clubIds = jdbc.sql("""
                        SELECT c.public_id
                        FROM club_memberships m JOIN clubs c ON c.id = m.club_id AND c.deleted_at IS NULL
                        WHERE m.user_id = :user AND m.status = 'ACTIVE'
                          AND (c.owner_user_id = :user
                               OR EXISTS (SELECT 1 FROM club_role_permissions p
                                          WHERE p.role_id = m.role_id AND p.permission = 'CLUB_MANAGE'))
                          AND EXISTS (SELECT 1 FROM events e WHERE e.host_club_id = c.id AND e.deleted_at IS NULL)
                        ORDER BY c.id
                        """)
                .param("user", userId)
                .query(UUID.class)
                .list();
        return new ManagedPresence(personal, clubIds);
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

    /** 동아리 공유 페이지의 공개 행사 한 줄 */
    public record ShareClubEvent(UUID eventId, String title, Instant startsAt) {
    }

    /** 그 동아리 명의의 공개 · 아직 안 끝난 행사, 시작순 {@code limit}개 (동아리 공유 페이지) */
    @NoEventManager("공개 행사만")
    @NoClubPermission("공개 행사만 (동아리 공유 페이지)")
    @Transactional(readOnly = true)
    public List<ShareClubEvent> clubUpcoming(UUID clubId, int limit) {
        return jdbc.sql("""
                        SELECT e.public_id, e.title, e.starts_at FROM events e JOIN clubs c ON c.id = e.host_club_id
                        WHERE c.public_id = :club AND e.status = 'PUBLISHED' AND e.deleted_at IS NULL
                          AND e.last_ends_at > :now
                        ORDER BY e.starts_at, e.id
                        LIMIT :limit
                        """)
                .param("club", clubId)
                .param("now", Timestamp.from(clock.instant()))
                .param("limit", limit)
                .query((rs, n) -> new ShareClubEvent(rs.getObject("public_id", UUID.class), rs.getString("title"),
                        EventStore.instant(rs, "starts_at")))
                .list();
    }

    private ManagedEvents managed(String owner, long ownerId, When when) {
        String condition = when == When.UPCOMING ? "e.last_ends_at > :now ORDER BY e.starts_at, e.id"
                : "e.last_ends_at <= :now ORDER BY e.starts_at DESC, e.id DESC";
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
                            OldEventKind.valueOf(rs.getString("kind")), EventStatus.valueOf(rs.getString("status")),
                            EventStore.instant(rs, "starts_at"), EventStore.instant(rs, "ends_at"),
                            poster == null ? null : photoUrls.published(poster, PhotoKeys.Variant.THUMB),
                            reviewKind == null ? null : new ManagedReview(RevisionKind.valueOf(reviewKind),
                                    RevisionStatus.valueOf(rs.getString("review_status"))));
                })
                .list());
    }

    private EventDetail.Host host(EventStore.Row row) {
        if (row.source() != null) {
            return new EventDetail.Host(null, row.source().hostName());
        }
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
