package scene.board;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** 글 하나 (본문 전체) */
public record PostDetail(UUID postId, PostKind kind, String title, String body, PostAuthor author,
        Instant createdAt, @Nullable Instant editedAt, boolean pinned, @Nullable PostSchedule schedule,
        long likeCount, long commentCount, boolean likedByMe) {
}
