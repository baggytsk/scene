package scene.board;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.club.NoClubPermission;
import scene.club.RequiresClubMember;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.sql.Like;
import scene.user.ProfileText;
import scene.common.time.SceneTime;
import scene.common.web.IdCursor;

/** 게시판 읽기: 목록 · 글 하나 · 댓글 · 다가오는 일정 · 내 글 활동 (FN-5) */
@Service
public class BoardQueryService {

    static final int PAGE_SIZE = 20;
    static final int SCHEDULE_LIMIT = 50;
    static final int MIN_SEARCH = 2;

    /** 내 글. 목록과 숫자가 함께 쓴다 */
    private static final String WRITTEN = "p.deleted_at IS NULL AND p.author_user_id = :viewer";
    /** 볼 수 있는 글에 단 살아 있는 내 댓글. 목록과 숫자가 함께 쓴다 */
    private static final String MY_COMMENT = "pc.author_user_id = :viewer AND pc.deleted_at IS NULL "
            + "AND p.deleted_at IS NULL AND " + BoardStore.VISIBLE;

    private final BoardStore store;
    private final BoardQueries queries;
    private final JdbcClient jdbc;
    private final Clock clock;

    BoardQueryService(BoardStore store, BoardQueries queries, JdbcClient jdbc, Clock clock) {
        this.store = store;
        this.queries = queries;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** 내 글 활동 종류 */
    public enum MyPostType {
        WRITTEN, LIKED, COMMENTED
    }

    /**
     * 최신순 20개. 첫 페이지에만 고정 공지. {@code categoryId}는 그 카테고리 글만, {@code uncategorized}는 일반 글만
     * (이때는 고정 공지도 없다). {@code q}는 제목 · 본문에 든 글자(두 글자부터, 대소문자 구분 없음)이고 고정 공지도 없다.
     * 찾은 말은 저장하지 않는다
     */
    @RequiresClubMember
    @Transactional(readOnly = true)
    public PostPage list(UUID clubId, long userId, @Nullable PostKind kind, @Nullable UUID categoryId,
            boolean uncategorized, @Nullable String q, @Nullable String cursor) {
        String word = ProfileText.clean(q);
        if (word != null && word.length() < MIN_SEARCH) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        long club = store.clubId(clubId);
        long before = cursor == null ? Long.MAX_VALUE : IdCursor.decode(cursor);
        List<PostSummary> items = store.summaries("""
                         WHERE p.club_id = :club AND p.deleted_at IS NULL AND p.id < :before
                           AND (CAST(:kind AS varchar) IS NULL OR p.kind = :kind)
                           AND (CAST(:category AS uuid) IS NULL OR cat.public_id = CAST(:category AS uuid))
                           AND (NOT :uncategorized OR (p.kind = 'POST' AND p.category_id IS NULL))
                           AND (CAST(:word AS text) IS NULL OR p.title ILIKE :word OR p.body ILIKE :word)
                           AND\s""" + BoardStore.VISIBLE + """

                         ORDER BY p.id DESC LIMIT :limit
                        """, userId, "club", club, "before", before, "kind", kind == null ? null : kind.name(),
                "category", categoryId, "uncategorized", uncategorized,
                "word", word == null ? null : Like.contains(word), "limit", PAGE_SIZE + 1);
        List<PostSummary> pinned = cursor != null || categoryId != null || uncategorized || word != null ? List.of() : store.summaries("""
                         WHERE p.club_id = :club AND p.pinned_at IS NOT NULL ORDER BY p.pinned_at DESC
                        """, userId, "club", club);
        return new PostPage(pinned, page(items), nextCursor(items, club));
    }

    @RequiresClubMember
    @Transactional(readOnly = true)
    public PostDetail detail(UUID clubId, long userId, UUID postId) {
        return store.detail(store.clubId(clubId), postId, userId);
    }

    @RequiresClubMember
    @Transactional(readOnly = true)
    public BoardLists.Comments comments(UUID clubId, long userId, UUID postId) {
        long club = store.clubId(clubId);
        return new BoardLists.Comments(queries.comments(store.postId(club, postId), userId));
    }

    /** 아직 안 끝난 일정 (끝이 있으면 끝 시각까지, 없으면 서울 날짜로 시작한 날까지), 시작순 */
    @RequiresClubMember
    @Transactional(readOnly = true)
    public BoardLists.Schedules schedule(UUID clubId) {
        long club = store.clubId(clubId);
        Instant now = clock.instant();
        return new BoardLists.Schedules(jdbc.sql("""
                        SELECT public_id, title, schedule_starts_at, schedule_ends_at, schedule_all_day, schedule_place
                        FROM posts
                        WHERE club_id = :club AND deleted_at IS NULL AND schedule_starts_at IS NOT NULL
                          AND CASE WHEN schedule_ends_at IS NULL THEN schedule_starts_at >= :todayStart
                                   ELSE schedule_ends_at > :now END
                        ORDER BY schedule_starts_at, id LIMIT :limit
                        """)
                .param("club", club)
                .param("todayStart", Timestamp.from(SceneTime.startOf(SceneTime.date(now))))
                .param("now", Timestamp.from(now))
                .param("limit", SCHEDULE_LIMIT)
                .query((rs, n) -> new BoardLists.ScheduleItem(rs.getObject("public_id", UUID.class),
                        rs.getString("title"), BoardStore.schedule(rs)))
                .list());
    }

    /**
     * 지금 활동 부원인 동아리(지우지 않은)의 살아 있는 글, 글 최신순. 댓글 단 글은 살아 있는 내 댓글이 있는 글만.
     * {@code clubId}가 있으면 그 동아리 글만
     */
    @NoClubPermission("내가 지금 활동 부원인 동아리의 글만 읽는다")
    @Transactional(readOnly = true)
    public BoardLists.MyPosts myPosts(long userId, MyPostType type, @Nullable UUID clubId, @Nullable String cursor) {
        long before = cursor == null ? Long.MAX_VALUE : IdCursor.decode(cursor);
        String condition = switch (type) {
            case WRITTEN -> WRITTEN;
            case LIKED -> "EXISTS (SELECT 1 FROM post_likes l WHERE l.post_id = p.id AND l.user_id = :viewer)";
            case COMMENTED -> """
                    EXISTS (SELECT 1 FROM post_comments mc
                            WHERE mc.post_id = p.id AND mc.author_user_id = :viewer AND mc.deleted_at IS NULL)""";
        };
        record Found(long id, long clubId, UUID clubPublicId, String clubName) {
        }
        List<Found> found = jdbc.sql("""
                        SELECT p.id, p.club_id, c.public_id AS club_public_id, c.name AS club_name
                        FROM posts p
                        JOIN clubs c ON c.id = p.club_id AND c.deleted_at IS NULL
                        JOIN club_memberships me ON me.club_id = p.club_id AND me.user_id = :viewer
                                                AND me.status = 'ACTIVE'
                        WHERE p.deleted_at IS NULL AND p.id < :before
                          AND (CAST(:club AS uuid) IS NULL OR c.public_id = :club) AND
                        """ + BoardStore.VISIBLE + " AND " + condition + " ORDER BY p.id DESC LIMIT :limit")
                .param("viewer", userId)
                .param("before", before)
                .param("club", clubId)
                .param("limit", PAGE_SIZE + 1)
                .query((rs, n) -> new Found(rs.getLong("id"), rs.getLong("club_id"),
                        rs.getObject("club_public_id", UUID.class), rs.getString("club_name")))
                .list();
        boolean more = found.size() > PAGE_SIZE;
        List<Found> shown = more ? found.subList(0, PAGE_SIZE) : found;
        List<BoardLists.MyPost> items = new ArrayList<>();
        if (!shown.isEmpty()) {
            List<PostSummary> summaries = store.summaries(" WHERE p.id IN (:ids) ORDER BY p.id DESC", userId,
                    "ids", shown.stream().map(Found::id).toList());
            for (int i = 0; i < shown.size(); i++) {
                Found f = shown.get(i);
                items.add(new BoardLists.MyPost(new BoardLists.PostClub(f.clubPublicId(), f.clubName()),
                        summaries.get(i)));
            }
        }
        return new BoardLists.MyPosts(items, more ? IdCursor.encode(shown.getLast().id()) : null);
    }

    /** 이 동아리에 단 내 댓글, 최신순 20개 */
    @RequiresClubMember
    @Transactional(readOnly = true)
    public BoardLists.MyComments myComments(UUID clubId, long userId, @Nullable String cursor) {
        record Found(long id, BoardLists.MyComment comment) {
        }
        List<Found> found = jdbc.sql("""
                        SELECT pc.id, pc.public_id, pc.body, pc.created_at, p.public_id AS post_public_id, p.title
                        FROM post_comments pc JOIN posts p ON p.id = pc.post_id
                        WHERE p.club_id = :club AND pc.id < :before AND
                        """ + MY_COMMENT + " ORDER BY pc.id DESC LIMIT :limit")
                .param("club", store.clubId(clubId))
                .param("viewer", userId)
                .param("before", cursor == null ? Long.MAX_VALUE : IdCursor.decode(cursor))
                .param("limit", PAGE_SIZE + 1)
                .query((rs, n) -> new Found(rs.getLong("id"),
                        new BoardLists.MyComment(rs.getObject("public_id", UUID.class), rs.getString("body"),
                                rs.getTimestamp("created_at").toInstant(), rs.getObject("post_public_id", UUID.class),
                                rs.getString("title"))))
                .list();
        boolean more = found.size() > PAGE_SIZE;
        List<Found> shown = more ? found.subList(0, PAGE_SIZE) : found;
        return new BoardLists.MyComments(shown.stream().map(Found::comment).toList(),
                more ? IdCursor.encode(shown.getLast().id()) : null);
    }

    /** 내 활동의 숫자: 동아리(내부 번호)마다 내 글 */
    @Transactional(readOnly = true)
    public Map<Long, Integer> postCounts(long userId) {
        return counts("SELECT p.club_id, count(*) AS n FROM posts p WHERE " + WRITTEN + " GROUP BY p.club_id", userId);
    }

    /** 내 활동의 숫자: 동아리(내부 번호)마다 좋아요한 글. 목록(LIKED)과 같은 조건으로 센다 */
    @Transactional(readOnly = true)
    public Map<Long, Integer> likedCounts(long userId) {
        return counts("SELECT p.club_id, count(*) AS n FROM posts p WHERE p.deleted_at IS NULL AND "
                + BoardStore.VISIBLE
                + " AND EXISTS (SELECT 1 FROM post_likes l WHERE l.post_id = p.id AND l.user_id = :viewer)"
                + " GROUP BY p.club_id", userId);
    }

    /** 내 활동의 숫자: 동아리(내부 번호)마다 내 댓글 */
    @Transactional(readOnly = true)
    public Map<Long, Integer> commentCounts(long userId) {
        return counts("SELECT p.club_id, count(*) AS n FROM post_comments pc JOIN posts p ON p.id = pc.post_id WHERE "
                + MY_COMMENT + " GROUP BY p.club_id", userId);
    }

    private Map<Long, Integer> counts(String sql, long userId) {
        Map<Long, Integer> counts = new HashMap<>();
        jdbc.sql(sql).param("viewer", userId).query(rs -> {
            counts.put(rs.getLong("club_id"), rs.getInt("n"));
        });
        return counts;
    }

    private static List<PostSummary> page(List<PostSummary> items) {
        return items.size() > PAGE_SIZE ? items.subList(0, PAGE_SIZE) : items;
    }

    /** 21번째가 있으면 20번째 글의 내부 ID로 커서 */
    private @Nullable String nextCursor(List<PostSummary> items, long club) {
        if (items.size() <= PAGE_SIZE) {
            return null;
        }
        UUID last = items.get(PAGE_SIZE - 1).postId();
        return IdCursor.encode(jdbc.sql("SELECT id FROM posts WHERE club_id = :club AND public_id = :post")
                .param("club", club)
                .param("post", last)
                .query(Long.class)
                .single());
    }
}
