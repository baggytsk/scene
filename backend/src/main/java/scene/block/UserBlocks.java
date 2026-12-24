package scene.block;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.photo.PhotoKeys;
import scene.photo.PhotoUrls;
import scene.user.WithdrawalCompleted;

/**
 * 회원 차단 (FN-7). 차단한 사람에게만 적용되고 상대에게 알리지 않는다.
 * 안 보이는 것: 자유 글 · 댓글 · 댓글 알림. 공지 · 예약 · 부원 목록은 그대로 보인다 (동아리 운영 정보).
 */
@Service
public class UserBlocks {

    private final JdbcClient jdbc;
    private final PhotoUrls photoUrls;
    private final Clock clock;

    UserBlocks(JdbcClient jdbc, PhotoUrls photoUrls, Clock clock) {
        this.jdbc = jdbc;
        this.photoUrls = photoUrls;
        this.clock = clock;
    }

    public record BlockedUser(UUID userId, @Nullable String nickname, @Nullable String photoUrl, Instant blockedAt) {
    }

    public record BlockedUsers(List<BlockedUser> items) {
    }

    /** 목록 질의에 끼우는 조건: {@code :viewer}가 이 작성자를 차단했나. {@code authorColumn}은 코드에 적힌 열 이름만 */
    public static String blockedByViewer(String authorColumn) {
        return "EXISTS (SELECT 1 FROM user_blocks ub WHERE ub.blocker_user_id = :viewer AND ub.blocked_user_id = "
                + authorColumn + ")";
    }

    /** 이 사람들 중 {@code blocked}를 차단한 사람 */
    public Set<Long> blockersOf(long blocked, Collection<Long> candidates) {
        if (candidates.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("""
                        SELECT blocker_user_id FROM user_blocks
                        WHERE blocked_user_id = :blocked AND blocker_user_id IN (:candidates)
                        """)
                .param("blocked", blocked)
                .param("candidates", candidates)
                .query(Long.class)
                .list());
    }

    @Transactional(readOnly = true)
    public BlockedUsers list(long userId) {
        return new BlockedUsers(jdbc.sql("""
                        SELECT u.public_id, u.nickname, p.public_id AS photo_public_id, b.created_at
                        FROM user_blocks b JOIN users u ON u.id = b.blocked_user_id
                        LEFT JOIN photos p ON p.id = u.profile_photo_id
                        WHERE b.blocker_user_id = :user
                        ORDER BY b.created_at DESC, b.blocked_user_id DESC
                        """)
                .param("user", userId)
                .query((rs, n) -> {
                    UUID photo = rs.getObject("photo_public_id", UUID.class);
                    return new BlockedUser(rs.getObject("public_id", UUID.class), rs.getString("nickname"),
                            photo == null ? null : photoUrls.published(photo, PhotoKeys.Variant.THUMB),
                            rs.getTimestamp("created_at").toInstant());
                })
                .list());
    }

    /** 멱등. 처음 차단한 시각을 둔다 */
    @Transactional
    public void block(long userId, UUID target) {
        long blocked = jdbc.sql("SELECT id FROM users WHERE public_id = :target AND status <> 'WITHDRAWN'")
                .param("target", target)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.USER_NOT_FOUND));
        if (blocked == userId) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        jdbc.sql("""
                        INSERT INTO user_blocks (blocker_user_id, blocked_user_id, created_at)
                        VALUES (:user, :blocked, :now) ON CONFLICT DO NOTHING
                        """)
                .param("user", userId)
                .param("blocked", blocked)
                .param("now", Timestamp.from(clock.instant()))
                .update();
    }

    @Transactional
    public void unblock(long userId, UUID target) {
        jdbc.sql("""
                        DELETE FROM user_blocks WHERE blocker_user_id = :user
                          AND blocked_user_id = (SELECT id FROM users WHERE public_id = :target)
                        """)
                .param("user", userId)
                .param("target", target)
                .update();
    }

    @EventListener
    void withdrawn(WithdrawalCompleted event) {
        jdbc.sql("DELETE FROM user_blocks WHERE blocker_user_id = :user OR blocked_user_id = :user")
                .param("user", event.userId())
                .update();
    }
}
