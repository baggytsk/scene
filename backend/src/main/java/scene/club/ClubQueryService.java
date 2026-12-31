package scene.club;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.code.Genre;
import scene.common.code.Region;
import scene.common.code.SearchWords;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.sql.Like;
import scene.common.web.ShareLinks;
import scene.photo.PhotoKeys;
import scene.photo.PhotoUrls;

/** 동아리 찾기 · 미리보기 (FN-22). 공개라 동아리 권한 검사가 없다. 지운 동아리는 나오지 않는다 */
@Service
public class ClubQueryService {

    /** 가입 신청이 저절로 끝나는 기간. 일괄 처리 전에도 읽을 때 지난 신청은 대기로 보지 않는다 */
    static final Duration APPLICATION_TTL = Duration.ofDays(30);

    /** 목록에 싣는 소개 앞부분 */
    static final int SUMMARY_INTRO_LENGTH = 120;

    private static final String CLUB_FROM = """
            FROM clubs c
            LEFT JOIN schools s ON s.id = c.school_id
            LEFT JOIN photos p ON p.id = c.cover_photo_id
            WHERE c.deleted_at IS NULL
            """;

    private static final String CLUB_COLUMNS = """
            SELECT c.id, c.public_id, c.type, c.name, c.region, c.intro, c.recruiting, c.join_policy, c.created_at,
                   s.public_id AS school_public_id, s.name AS school_name, p.public_id AS cover_public_id
            """;

    /** 낱말 하나가 글자(이름 · 학교)나 이름표(지역 · 크루의 장르)에 맞는다. #은 낱말 번호 */
    private static final String WORD_MATCHES = """
            (concat_ws(' ', c.name, s.name) ILIKE :word#
             OR c.region = ANY (string_to_array(:region#, ','))
             OR (c.type = 'CREW' AND EXISTS (SELECT 1 FROM club_genres g
                 WHERE g.club_id = c.id AND g.genre = ANY (string_to_array(:genres#, ',')))))
            """;

    /** 동아리는 올장르라 어느 장르 낱말에도 맞는다 */
    private static final String ALL_GENRES_MATCH = "(c.type = 'CLUB' AND :genres# <> '')";

    private final JdbcClient jdbc;
    private final PhotoUrls photoUrls;
    private final ShareLinks shareLinks;
    private final Clock clock;
    private final SecretKey cursorKey;

    ClubQueryService(JdbcClient jdbc, PhotoUrls photoUrls, ShareLinks shareLinks, Clock clock, SecretKey accessTokenKey) {
        this.jdbc = jdbc;
        this.photoUrls = photoUrls;
        this.shareLinks = shareLinks;
        this.clock = clock;
        this.cursorKey = accessTokenKey;
    }

    /** 찾기 조건. 비어 있는 조건은 걸지 않는다. {@code q}의 낱말은 모두 맞아야 한다 */
    public record Search(@Nullable String q, @Nullable UUID schoolId, @Nullable Region region,
            @Nullable String cursor, int size) {
    }

    /** 최근 활동 순({@link ClubActivity}) 한 페이지. 한 개 더 읽어 다음이 있는지 본다 */
    @Transactional(readOnly = true)
    public ClubSummary.Page search(Search search) {
        StringBuilder sql = new StringBuilder();
        Map<String, Object> params = new HashMap<>();
        List<String> direct = new ArrayList<>();
        if (search.q() != null && !search.q().isBlank()) {
            for (String word : SearchWords.of(search.q().strip())) {
                String n = String.valueOf(params.size());
                String matches = WORD_MATCHES.replace("#", n);
                direct.add(matches);
                sql.append(" AND (").append(matches).append(" OR ").append(ALL_GENRES_MATCH.replace("#", n)).append(")");
                params.put("word" + n, Like.contains(word));
                params.put("region" + n, SearchWords.codes(word, Region.values(), Region::label));
                params.put("genres" + n, SearchWords.genres(word));
            }
        }
        if (search.schoolId() != null) {
            sql.append(" AND s.public_id = :school");
            params.put("school", search.schoolId());
        }
        if (search.region() != null) {
            sql.append(" AND c.region = :region");
            params.put("region", search.region().name());
        }
        Integer total = search.cursor() != null ? null
                : jdbc.sql("SELECT count(*) " + CLUB_FROM + sql).params(params).query(Integer.class).single();
        // 올장르여야만 맞는 동아리는 뒤로 모은다
        String byAllGenres = direct.isEmpty() ? "false" : "NOT (" + String.join(" AND ", direct) + ")";
        ClubCursor cursor = search.cursor() == null ? null : ClubCursor.decode(search.cursor(), cursorKey);
        // DB가 마이크로초까지 저장해 커서와 같은 자리에서 자른다
        Instant asOf = cursor instanceof ClubCursor.ByActivity c ? c.asOf()
                : clock.instant().truncatedTo(ChronoUnit.MICROS);
        String after = switch (cursor) {
            case null -> "";
            case ClubCursor.ByActivity c -> {
                params.put("byAll", c.byAllGenres());
                params.put("lastActive", Timestamp.from(c.lastActiveAt()));
                params.put("last", c.last());
                yield " WHERE f.by_all_genres > :byAll OR (f.by_all_genres = :byAll"
                        + " AND (f.last_active_at, f.public_id) < (:lastActive, :last))";
            }
            case ClubCursor.ByCreation c -> {
                params.put("last", c.last());
                yield " WHERE f.public_id < :last";
            }
        };
        String order = cursor instanceof ClubCursor.ByCreation ? "" : "f.by_all_genres, f.last_active_at DESC, ";
        params.put("asOf", Timestamp.from(asOf));
        params.put("limit", search.size() + 1);

        record Found(Row club, Instant lastActiveAt, boolean byAllGenres) {
        }
        List<Found> rows = jdbc.sql("SELECT * FROM (" + CLUB_COLUMNS + ", " + ClubActivity.LAST_ACTIVE_AT
                        + " AS last_active_at, " + byAllGenres + " AS by_all_genres " + CLUB_FROM + sql + ") f" + after
                        + " ORDER BY " + order + "f.public_id DESC LIMIT :limit")
                .params(params)
                .query((rs, n) -> new Found(row(rs, n), rs.getTimestamp("last_active_at").toInstant(),
                        rs.getBoolean("by_all_genres")))
                .list();
        String next = null;
        if (rows.size() > search.size()) {
            rows = rows.subList(0, search.size());
            Found last = rows.getLast();
            next = cursor instanceof ClubCursor.ByCreation
                    ? new ClubCursor.ByCreation(last.club().publicId()).encode()
                    : new ClubCursor.ByActivity(asOf, last.byAllGenres(), last.lastActiveAt(), last.club().publicId()).encode(cursorKey);
        }
        List<Long> ids = rows.stream().map(f -> f.club().id()).toList();
        Map<Long, List<Genre>> genres = genres(ids);
        Map<Long, Integer> counts = memberCounts(ids);
        List<ClubSummary> items = rows.stream()
                .map(f -> {
                    Row r = f.club();
                    return new ClubSummary(r.publicId(), r.type(), r.name(), r.school(), r.region(),
                            genres.getOrDefault(r.id(), List.of()), r.type() == ClubType.CLUB, r.recruiting(),
                            cover(r.coverPublicId()), counts.getOrDefault(r.id(), 0), shorten(r.intro()),
                            f.lastActiveAt(), f.byAllGenres());
                })
                .toList();
        return new ClubSummary.Page(items, next, total);
    }

    /** 글자(코드 포인트) 가운데를 자르지 않는다 */
    private static @Nullable String shorten(@Nullable String intro) {
        return intro == null || intro.codePointCount(0, intro.length()) <= SUMMARY_INTRO_LENGTH ? intro
                : intro.substring(0, intro.offsetByCodePoints(0, SUMMARY_INTRO_LENGTH));
    }

    /** 미리보기. 없거나 지운 동아리는 404 CLUB_NOT_FOUND. {@code userId}는 로그인했을 때만 */
    @NoClubPermission("공개 미리보기")
    @Transactional(readOnly = true)
    public ClubPreview preview(UUID clubId, @Nullable Long userId) {
        Row r = jdbc.sql(CLUB_COLUMNS + CLUB_FROM + " AND c.public_id = :club")
                .param("club", clubId)
                .query(this::row)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
        List<Long> ids = List.of(r.id());
        return new ClubPreview(r.publicId(), r.type(), r.name(), r.school(), r.region(),
                genres(ids).getOrDefault(r.id(), List.of()), r.type() == ClubType.CLUB, r.intro(), r.recruiting(), r.joinPolicy(),
                cover(r.coverPublicId()), r.createdAt(), memberCounts(ids).getOrDefault(r.id(), 0),
                userId == null ? null : myMembership(r.id(), userId), shareLinks.club(r.publicId()),
                practiceTimes(r.id()));
    }

    /** 월요일부터, 시작 시각 순 */
    private List<PracticeTime> practiceTimes(long clubId) {
        return jdbc.sql("""
                        SELECT weekday, to_char(starts_at, 'HH24:MI') AS starts_at, to_char(ends_at, 'HH24:MI') AS ends_at
                        FROM club_practice_times WHERE club_id = :club ORDER BY weekday, club_practice_times.starts_at
                        """)
                .param("club", clubId)
                .query((rs, n) -> new PracticeTime(DayOfWeek.of(rs.getInt("weekday")), rs.getString("starts_at"),
                        rs.getString("ends_at")))
                .list();
    }

    /** 신청 대기(30일 안) · 활동만. 끝난 멤버십 · 지난 신청은 없음 */
    private ClubPreview.@Nullable MyMembership myMembership(long clubId, long userId) {
        Instant cutoff = clock.instant().minus(APPLICATION_TTL);
        return jdbc.sql("""
                        SELECT m.status, m.applied_at, c.owner_user_id = m.user_id AS owner, r.public_id AS role_public_id,
                               m.nickname, m.bio, ph.public_id AS photo_public_id,
                               r.name AS role_name, r.staff AS role_staff, r.member_user_id IS NOT NULL AS role_manager,
                               array_to_string(ARRAY(SELECT p.permission FROM club_role_permissions p
                                                     WHERE p.role_id = m.role_id), ',') AS permissions
                        FROM club_memberships m
                        JOIN clubs c ON c.id = m.club_id
                        LEFT JOIN club_roles r ON r.club_id = m.club_id AND r.id = m.role_id
                        LEFT JOIN photos ph ON ph.id = m.profile_photo_id
                        WHERE m.club_id = :club AND m.user_id = :user
                          AND (m.status = 'ACTIVE'
                               OR (m.status = 'PENDING' AND (m.applied_at IS NULL OR m.applied_at > :cutoff)))
                        """)
                .param("club", clubId)
                .param("user", userId)
                .param("cutoff", Timestamp.from(cutoff))
                .query((rs, n) -> {
                    MembershipStatus status = MembershipStatus.valueOf(rs.getString("status"));
                    if (status != MembershipStatus.ACTIVE) {
                        Timestamp applied = rs.getTimestamp("applied_at");
                        return new ClubPreview.MyMembership(status, false, null, null, null, null, null,
                                applied == null ? null : applied.toInstant());
                    }
                    boolean owner = rs.getBoolean("owner");
                    UUID photo = rs.getObject("photo_public_id", UUID.class);
                    return new ClubPreview.MyMembership(status, owner,
                            MembershipQueryService.RoleRef.of(rs),
                            owner ? List.copyOf(EnumSet.allOf(ClubPermission.class))
                                    : ClubRoleService.ordered(ClubRoleService.parse(rs.getString("permissions"))),
                            rs.getString("nickname"), rs.getString("bio"),
                            photo == null ? null : photoUrls.internal(photo, PhotoKeys.Variant.THUMB), null);
                })
                .optional()
                .orElse(null);
    }

    /** 크루가 고른 장르. 동아리는 올장르라 싣지 않는다 */
    private Map<Long, List<Genre>> genres(Collection<Long> clubIds) {
        Map<Long, List<Genre>> result = new HashMap<>();
        if (clubIds.isEmpty()) {
            return result;
        }
        jdbc.sql("""
                        SELECT g.club_id, g.genre FROM club_genres g JOIN clubs c ON c.id = g.club_id
                        WHERE g.club_id IN (:ids) AND c.type = 'CREW' ORDER BY g.club_id, g.genre
                        """)
                .param("ids", clubIds)
                .query(rs -> {
                    result.computeIfAbsent(rs.getLong("club_id"), k -> new ArrayList<>())
                            .add(Genre.valueOf(rs.getString("genre")));
                });
        result.values().forEach(list -> list.sort(null));
        return result;
    }

    private Map<Long, Integer> memberCounts(Collection<Long> clubIds) {
        Map<Long, Integer> result = new HashMap<>();
        if (clubIds.isEmpty()) {
            return result;
        }
        jdbc.sql("""
                        SELECT club_id, count(*) AS n FROM club_memberships
                        WHERE club_id IN (:ids) AND status = 'ACTIVE'
                        GROUP BY club_id
                        """)
                .param("ids", clubIds)
                .query(rs -> {
                    result.put(rs.getLong("club_id"), rs.getInt("n"));
                });
        return result;
    }

    private ClubView.@Nullable Cover cover(@Nullable UUID photoId) {
        return photoId == null ? null
                : new ClubView.Cover(photoId, photoUrls.published(photoId, PhotoKeys.Variant.DISPLAY),
                        photoUrls.published(photoId, PhotoKeys.Variant.THUMB));
    }

    private Row row(ResultSet rs, int rowNum) throws SQLException {
        UUID schoolId = rs.getObject("school_public_id", UUID.class);
        return new Row(rs.getLong("id"), rs.getObject("public_id", UUID.class),
                ClubType.valueOf(rs.getString("type")), rs.getString("name"),
                schoolId == null ? null : new ClubView.SchoolRef(schoolId, rs.getString("school_name")),
                Region.valueOf(rs.getString("region")), rs.getString("intro"), rs.getBoolean("recruiting"),
                JoinPolicy.valueOf(rs.getString("join_policy")), rs.getTimestamp("created_at").toInstant(),
                rs.getObject("cover_public_id", UUID.class));
    }

    private record Row(long id, UUID publicId, ClubType type, String name, ClubView.@Nullable SchoolRef school,
            Region region, @Nullable String intro, boolean recruiting, JoinPolicy joinPolicy, Instant createdAt,
            @Nullable UUID coverPublicId) {
    }
}
