package scene.board;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import scene.block.UserBlocks;
import scene.club.ClubPermission;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.photo.PhotoKeys;
import scene.photo.PhotoPurpose;
import scene.photo.PhotoService;
import scene.photo.PhotoUrls;

/**
 * 게시판 표 읽기 · 잠금. 권한 애너테이션은 서비스가 달고, 여기는 내부 ID로 바로 쓴다.
 *
 * <p>잠금 순서: 동아리 행 {@code FOR SHARE}(고정이 끼면 {@code FOR NO KEY UPDATE}) → 내 멤버십 {@code FOR SHARE}
 * → 글 → 댓글. 나가기 · 강퇴 · 역할 쓰기 · 예약과 같은 방향이다.
 */
@Component
class BoardStore {

    /** 글 행 + 작성자 + 수. {@code {body}}에 본문 식, {@code :viewer}에 보는 사람 */
    private static final String POST_SELECT = """
            SELECT p.id, p.public_id, p.kind, p.title, {body} AS body, p.created_at, p.edited_at,
                   p.pinned_at IS NOT NULL AS pinned,
                   p.schedule_starts_at, p.schedule_ends_at, p.schedule_all_day, p.schedule_place,
                   m.status = 'ACTIVE' AND u.status IN ('ACTIVE', 'SUSPENDED') AS author_active,
                   u.public_id AS author_public_id, coalesce(m.nickname, u.nickname) AS author_nickname,
                   r.name AS author_role, cat.public_id AS category_public_id, cat.name AS category_name,
                   (SELECT count(*) FROM post_likes l WHERE l.post_id = p.id) AS like_count,
                   (SELECT count(*) FROM post_comments pc WHERE pc.post_id = p.id AND pc.deleted_at IS NULL
                                                        AND NOT {blockedComment})
                       AS comment_count,
                   EXISTS (SELECT 1 FROM post_likes l WHERE l.post_id = p.id AND l.user_id = :viewer) AS liked
            FROM posts p
            JOIN club_memberships m ON m.club_id = p.club_id AND m.user_id = p.author_user_id
            JOIN users u ON u.id = p.author_user_id
            LEFT JOIN club_roles r ON r.id = m.role_id
            LEFT JOIN post_categories cat ON cat.id = p.category_id
            """.replace("{blockedComment}", UserBlocks.blockedByViewer("pc.author_user_id"));

    /** {@code :viewer}가 차단한 사람의 자유 글이 아님. 공지는 운영 정보라 차단해도 보인다 */
    static final String VISIBLE = "(p.kind = 'NOTICE' OR NOT " + UserBlocks.blockedByViewer("p.author_user_id") + ")";

    private final JdbcClient jdbc;
    private final PhotoService photos;
    private final PhotoUrls photoUrls;

    BoardStore(JdbcClient jdbc, PhotoService photos, PhotoUrls photoUrls) {
        this.jdbc = jdbc;
        this.photos = photos;
        this.photoUrls = photoUrls;
    }

    /** 쓰는 사람: 지금 활동 부원이고, 소유자인지와 역할 권한 */
    record Writer(long userId, boolean owner, Set<String> permissions) {

        boolean has(ClubPermission permission) {
            return owner || permissions.contains(permission.name());
        }

        void require(ClubPermission permission) {
            if (!has(permission)) {
                throw new SceneException(ErrorCode.FORBIDDEN);
            }
        }
    }

    /** 잠근 글 행 */
    record LockedPost(long id, UUID publicId, long authorId, PostKind kind, boolean pinned,
            @Nullable PostSchedule schedule) {
    }

    /** 잠근 댓글 행 */
    record LockedComment(long id, long authorId, @Nullable Long parentId) {
    }

    // ── 잠금 ──

    /** 쓰기의 첫 읽기. 고정 수를 세는 쓰기는 {@code exclusive}(FOR NO KEY UPDATE) */
    long lockClub(UUID clubPublicId, boolean exclusive) {
        return jdbc.sql("SELECT id FROM clubs WHERE public_id = :club AND deleted_at IS NULL "
                        + (exclusive ? "FOR NO KEY UPDATE" : "FOR SHARE"))
                .param("club", clubPublicId)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
    }

    /**
     * 동아리 행을 잡은 뒤 내 멤버십을 {@code FOR SHARE}로 잡으며 권한을 다시 본다.
     * 메서드 보안의 검사는 트랜잭션 밖이라, 그 사이 나가기 · 강퇴 · 권한 빼기가 끼면 여기서 막는다.
     * 외부 조인의 빈 쪽은 잠글 수 없어 안쪽 조인으로 읽는다. 행이 없으면 403
     */
    Writer writer(long clubId, long userId) {
        return jdbc.sql("""
                        SELECT c.owner_user_id = m.user_id AS owner,
                               ARRAY(SELECT p.permission FROM club_role_permissions p WHERE p.role_id = m.role_id)
                                   AS permissions
                        FROM club_memberships m
                        JOIN users u ON u.id = m.user_id AND u.status = 'ACTIVE'
                        JOIN clubs c ON c.id = m.club_id
                        WHERE m.club_id = :club AND m.user_id = :user AND m.status = 'ACTIVE'
                        FOR SHARE OF m
                        """)
                .param("club", clubId)
                .param("user", userId)
                .query((rs, n) -> new Writer(userId, rs.getBoolean("owner"), strings(rs.getArray("permissions"))))
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.FORBIDDEN));
    }

    /** 글 행 {@code FOR NO KEY UPDATE}. 없거나 지운 글은 404 */
    LockedPost lockPost(long clubId, UUID postPublicId) {
        return jdbc.sql("""
                        SELECT id, public_id, author_user_id, kind, pinned_at IS NOT NULL AS pinned,
                               schedule_starts_at, schedule_ends_at, schedule_all_day, schedule_place
                        FROM posts WHERE club_id = :club AND public_id = :post AND deleted_at IS NULL
                        FOR NO KEY UPDATE
                        """)
                .param("club", clubId)
                .param("post", postPublicId)
                .query((rs, n) -> new LockedPost(rs.getLong("id"), rs.getObject("public_id", UUID.class),
                        rs.getLong("author_user_id"), PostKind.valueOf(rs.getString("kind")),
                        rs.getBoolean("pinned"), schedule(rs)))
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.POST_NOT_FOUND));
    }

    /** 댓글을 다는 글 */
    record SharedPost(long id, long authorId, boolean notice) {
    }

    /** 댓글을 다는 글 {@code FOR SHARE} (지우기와 겹치게) */
    SharedPost sharePost(long clubId, UUID postPublicId) {
        return jdbc.sql("""
                        SELECT id, author_user_id, kind = 'NOTICE' AS notice FROM posts
                        WHERE club_id = :club AND public_id = :post AND deleted_at IS NULL FOR SHARE
                        """)
                .param("club", clubId)
                .param("post", postPublicId)
                .query((rs, n) -> new SharedPost(rs.getLong("id"), rs.getLong("author_user_id"),
                        rs.getBoolean("notice")))
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.POST_NOT_FOUND));
    }

    /** 같은 글의 살아 있는 댓글. {@code share}면 FOR SHARE(답글의 부모), 아니면 FOR NO KEY UPDATE(지우기) */
    LockedComment lockComment(long postId, UUID commentPublicId, boolean share) {
        return jdbc.sql("""
                        SELECT id, author_user_id, parent_comment_id FROM post_comments
                        WHERE post_id = :post AND public_id = :comment AND deleted_at IS NULL
                        """ + (share ? "FOR SHARE" : "FOR NO KEY UPDATE"))
                .param("post", postId)
                .param("comment", commentPublicId)
                .query((rs, n) -> new LockedComment(rs.getLong("id"), rs.getLong("author_user_id"),
                        rs.getObject("parent_comment_id", Long.class)))
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.COMMENT_NOT_FOUND));
    }

    /** 이 동아리의 카테고리 내부 ID. 동아리 행을 잡은 뒤 부른다 (그 사이 지워지지 않는다) */
    long categoryId(long clubId, UUID categoryPublicId) {
        return jdbc.sql("SELECT id FROM post_categories WHERE club_id = :club AND public_id = :category")
                .param("club", clubId)
                .param("category", categoryPublicId)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.POST_CATEGORY_NOT_FOUND));
    }

    int pinnedCount(long clubId) {
        return jdbc.sql("SELECT count(*) FROM posts WHERE club_id = :club AND pinned_at IS NOT NULL")
                .param("club", clubId)
                .query(Integer.class)
                .single();
    }

    /** 알림 받을 활동 부원 (활동 회원), 한 사람 빼고 */
    List<Long> activeMembersExcept(long clubId, long except) {
        return jdbc.sql("""
                        SELECT m.user_id FROM club_memberships m JOIN users u ON u.id = m.user_id
                        WHERE m.club_id = :club AND m.status = 'ACTIVE' AND u.status = 'ACTIVE' AND m.user_id <> :except
                        ORDER BY m.user_id
                        """)
                .param("club", clubId)
                .param("except", except)
                .query(Long.class)
                .list();
    }

    /** 지금 그 동아리 활동 부원(활동 회원)인지. 댓글 · 지움 알림을 받을지 */
    boolean isActiveMember(long clubId, long userId) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM club_memberships m JOIN users u ON u.id = m.user_id
                                       WHERE m.club_id = :club AND m.user_id = :user
                                         AND m.status = 'ACTIVE' AND u.status = 'ACTIVE')
                        """)
                .param("club", clubId)
                .param("user", userId)
                .query(Boolean.class)
                .single();
    }

    // ── 읽기 ──

    /** 읽기의 동아리 내부 ID (권한 검사가 이미 지운 동아리를 막았다) */
    long clubId(UUID clubPublicId) {
        return jdbc.sql("SELECT id FROM clubs WHERE public_id = :club AND deleted_at IS NULL")
                .param("club", clubPublicId)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.CLUB_NOT_FOUND));
    }

    /** 살아 있는 글의 내부 ID */
    long postId(long clubId, UUID postPublicId) {
        return jdbc.sql("SELECT id FROM posts WHERE club_id = :club AND public_id = :post AND deleted_at IS NULL")
                .param("club", clubId)
                .param("post", postPublicId)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.POST_NOT_FOUND));
    }

    /** 글 목록 항목들. {@code where}는 {@code WHERE …} 뒤 정렬 · 개수까지, 매개변수는 {@code params} */
    List<PostSummary> summaries(String where, long viewer, Object... params) {
        var spec = jdbc.sql(POST_SELECT.replace("{body}", "left(p.body, 100)") + where).param("viewer", viewer);
        for (int i = 0; i < params.length; i += 2) {
            spec = spec.param((String) params[i], params[i + 1]);
        }
        return spec.query((rs, n) -> new PostSummary(rs.getObject("public_id", UUID.class),
                        PostKind.valueOf(rs.getString("kind")), rs.getString("title"), rs.getString("body"),
                        author(rs), instant(rs, "created_at"), instant(rs, "edited_at"), rs.getBoolean("pinned"),
                        schedule(rs), rs.getLong("like_count"), rs.getLong("comment_count"), rs.getBoolean("liked"),
                        category(rs)))
                .list();
    }

    PostDetail detail(long clubId, UUID postPublicId, long viewer) {
        return jdbc.sql(POST_SELECT.replace("{body}", "p.body")
                        + " WHERE p.club_id = :club AND p.public_id = :post AND p.deleted_at IS NULL AND " + VISIBLE)
                .param("viewer", viewer)
                .param("club", clubId)
                .param("post", postPublicId)
                .query((rs, n) -> new PostDetail(rs.getObject("public_id", UUID.class),
                        PostKind.valueOf(rs.getString("kind")), rs.getString("title"), rs.getString("body"),
                        author(rs), instant(rs, "created_at"), instant(rs, "edited_at"), rs.getBoolean("pinned"),
                        schedule(rs), rs.getLong("like_count"), rs.getLong("comment_count"), rs.getBoolean("liked"),
                        photos(rs.getLong("id")), category(rs)))
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.POST_NOT_FOUND));
    }

    // ── 사진 ──

    private record Attached(long id, UUID publicId) {
    }

    private List<Attached> attached(long postId) {
        return jdbc.sql("""
                        SELECT ph.id, ph.public_id FROM post_photos pp JOIN photos ph ON ph.id = pp.photo_id
                        WHERE pp.post_id = :post ORDER BY pp.position
                        """)
                .param("post", postId)
                .query((rs, n) -> new Attached(rs.getLong("id"), rs.getObject("public_id", UUID.class)))
                .list();
    }

    private List<PostDetail.Photo> photos(long postId) {
        return attached(postId).stream()
                .map(p -> new PostDetail.Photo(p.publicId(), photoUrls.internal(p.publicId(), PhotoKeys.Variant.DISPLAY),
                        photoUrls.internal(p.publicId(), PhotoKeys.Variant.THUMB)))
                .toList();
    }

    /**
     * 글 사진을 요청 순서대로 둔다. 이미 이 글에 붙은 사진은 그대로, 새 사진은 내가 이 동아리에 올린 것만
     * (아니면 400 {@code PHOTO_NOT_USABLE}), 빠진 사진은 지운 표시. 파일 복사가 끼므로 다른 쓰기를 모두 마친 뒤 부른다
     */
    void replacePhotos(long clubId, long postId, long userId, List<UUID> photoIds) {
        Map<UUID, Long> before = new HashMap<>();
        for (Attached photo : attached(postId)) {
            before.put(photo.publicId(), photo.id());
        }
        List<Long> ordered = new ArrayList<>();
        for (UUID photoId : photoIds) {
            Long existing = before.remove(photoId);
            ordered.add(existing != null ? existing : photos.use(photoId, userId, PhotoPurpose.CLUB_POST, clubId));
        }
        photos.discardPostPhotos(postId, before.values());
        jdbc.sql("DELETE FROM post_photos WHERE post_id = :post").param("post", postId).update();
        for (int i = 0; i < ordered.size(); i++) {
            jdbc.sql("""
                            INSERT INTO post_photos (club_id, post_id, photo_id, position)
                            VALUES (:club, :post, :photo, :position)
                            """)
                    .param("club", clubId)
                    .param("post", postId)
                    .param("photo", ordered.get(i))
                    .param("position", i)
                    .update();
        }
    }

    /** 글에 붙은 사진 (순서대로) */
    List<Long> photoIds(long postId) {
        return attached(postId).stream().map(Attached::id).toList();
    }

    /** 지운 글의 사진. 행은 기록으로 남긴다 */
    void discardPhotos(long postId) {
        photos.discardPostPhotos(postId, photoIds(postId));
    }

    static PostAuthor author(ResultSet rs) throws SQLException {
        if (!rs.getBoolean("author_active")) {
            return PostAuthor.LEFT;
        }
        return new PostAuthor(false, rs.getObject("author_public_id", UUID.class), rs.getString("author_nickname"),
                rs.getString("author_role"));
    }

    private static @Nullable PostCategory category(ResultSet rs) throws SQLException {
        UUID id = rs.getObject("category_public_id", UUID.class);
        return id == null ? null : new PostCategory(id, rs.getString("category_name"));
    }

    static @Nullable PostSchedule schedule(ResultSet rs) throws SQLException {
        Timestamp starts = rs.getTimestamp("schedule_starts_at");
        if (starts == null) {
            return null;
        }
        return new PostSchedule(rs.getBoolean("schedule_all_day"), starts.toInstant(),
                instant(rs, "schedule_ends_at"), rs.getString("schedule_place"));
    }

    static @Nullable Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static Set<String> strings(Array array) throws SQLException {
        return new HashSet<>(Arrays.asList((String[]) array.getArray()));
    }
}
