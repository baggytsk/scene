package scene.activity;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.block.UserBlocks;
import scene.club.NoClubPermission;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;

/**
 * 좋아요한 댓글 (내 활동). 동아리 게시판 댓글과 행사 댓글을 좋아요한 최신순으로 합친다.
 * 지금 볼 수 있는 것만: 지운 댓글 · 지운 글 · 나간 동아리 · 차단한 작성자 · 공개되지 않은 행사는 뺀다.
 * 본인만 본다.
 */
@Service
public class LikedCommentsService {

    static final int PAGE_SIZE = 20;

    private final JdbcClient jdbc;

    LikedCommentsService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record LikedComments(List<LikedComment> items, @Nullable String nextCursor) {
    }

    /**
     * @param kind       POST(동아리 게시판) · EVENT(행사). kind에 맞는 칸만 채워진다
     * @param clubId     POST일 때 동아리, {@code postId} · {@code postTitle}은 원글
     * @param eventId    EVENT일 때 행사, {@code eventTitle}은 행사 이름
     */
    public record LikedComment(UUID commentId, String body, Instant createdAt, String kind,
            @Nullable UUID clubId, @Nullable String clubName, @Nullable UUID postId, @Nullable String postTitle,
            @Nullable UUID eventId, @Nullable String eventTitle) {
    }

    /** 커서가 가리키는 마지막 항목: 좋아요한 시각, 종류, 댓글 내부 번호 */
    private record Cursor(Instant likedAt, String kind, long commentId) {
    }

    private record Found(Cursor cursor, LikedComment comment) {
    }

    @NoClubPermission("내가 좋아요한 댓글만 읽는다. 동아리 글은 지금 활동 부원인 동아리만")
    @Transactional(readOnly = true)
    public LikedComments mine(long userId, @Nullable String cursor) {
        Cursor before = cursor == null ? null : decode(cursor);
        List<Found> found = jdbc.sql("""
                        SELECT * FROM (
                            SELECT l.created_at AS liked_at, 'POST' AS kind, pc.id AS comment_internal_id,
                                   pc.public_id AS comment_id, pc.body, pc.created_at,
                                   c.public_id AS club_id, c.name AS club_name,
                                   p.public_id AS post_id, p.title AS post_title,
                                   NULL::uuid AS event_id, NULL::text AS event_title
                            FROM post_comment_likes l
                            JOIN post_comments pc ON pc.id = l.comment_id AND pc.deleted_at IS NULL
                            JOIN posts p ON p.id = pc.post_id AND p.deleted_at IS NULL
                            JOIN clubs c ON c.id = p.club_id AND c.deleted_at IS NULL
                            JOIN club_memberships me ON me.club_id = p.club_id AND me.user_id = :viewer
                                                    AND me.status = 'ACTIVE'
                            WHERE l.user_id = :viewer
                              AND (p.kind = 'NOTICE' OR NOT %s)
                              AND NOT %s
                            UNION ALL
                            SELECT l.created_at, 'EVENT', ec.id,
                                   ec.public_id, ec.body, ec.created_at,
                                   NULL, NULL, NULL, NULL,
                                   e.public_id, e.title
                            FROM event_comment_likes l
                            JOIN event_comments ec ON ec.id = l.comment_id AND ec.deleted_at IS NULL
                            JOIN events e ON e.id = ec.event_id AND e.deleted_at IS NULL
                                         AND e.status IN ('PUBLISHED', 'CANCELED')
                            WHERE l.user_id = :viewer AND NOT %s
                        ) liked
                        WHERE CAST(:before AS timestamptz) IS NULL
                           OR liked_at < :before
                           OR (liked_at = :before AND (kind > :beforeKind
                               OR (kind = :beforeKind AND comment_internal_id < :beforeId)))
                        ORDER BY liked_at DESC, kind, comment_internal_id DESC
                        LIMIT :limit
                        """.formatted(UserBlocks.blockedByViewer("p.author_user_id"), UserBlocks.blockedByViewer("pc.author_user_id"),
                        UserBlocks.blockedByViewer("ec.author_user_id")))
                .param("viewer", userId)
                .param("before", before == null ? null : Timestamp.from(before.likedAt()))
                .param("beforeKind", before == null ? "" : before.kind())
                .param("beforeId", before == null ? 0L : before.commentId())
                .param("limit", PAGE_SIZE + 1)
                .query((rs, n) -> new Found(
                        new Cursor(rs.getTimestamp("liked_at").toInstant(), rs.getString("kind"),
                                rs.getLong("comment_internal_id")),
                        new LikedComment(rs.getObject("comment_id", UUID.class), rs.getString("body"),
                                rs.getTimestamp("created_at").toInstant(), rs.getString("kind"),
                                rs.getObject("club_id", UUID.class), rs.getString("club_name"),
                                rs.getObject("post_id", UUID.class), rs.getString("post_title"),
                                rs.getObject("event_id", UUID.class), rs.getString("event_title"))))
                .list();
        boolean more = found.size() > PAGE_SIZE;
        List<Found> shown = more ? found.subList(0, PAGE_SIZE) : found;
        return new LikedComments(shown.stream().map(Found::comment).toList(),
                more ? encode(shown.getLast().cursor()) : null);
    }

    /** 앱에는 불투명한 문자열이다. 안은 좋아요한 시각(나노초) · 종류 · 댓글 내부 번호 */
    private static String encode(Cursor cursor) {
        long nanos = cursor.likedAt().getEpochSecond() * 1_000_000_000L + cursor.likedAt().getNano();
        String raw = nanos + ":" + cursor.kind() + ":" + cursor.commentId();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    /** 잘못된 커서는 400 VALIDATION_FAILED */
    private static Cursor decode(String cursor) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            String[] parts = raw.split(":");
            if (parts.length != 3 || !(parts[1].equals("POST") || parts[1].equals("EVENT"))) {
                throw new IllegalArgumentException("cursor");
            }
            long nanos = Long.parseLong(parts[0]);
            return new Cursor(Instant.ofEpochSecond(nanos / 1_000_000_000L, nanos % 1_000_000_000L), parts[1],
                    Long.parseLong(parts[2]));
        } catch (IllegalArgumentException e) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
    }
}
