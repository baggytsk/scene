package scene.board;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * 글 목록 항목.
 *
 * @param bodyPreview 본문 앞 100자
 * @param editedAt    작성자가 고친 시각 ('수정됨')
 * @param category    동아리가 정한 카테고리. 일반과 공지는 빈 값
 */
public record PostSummary(UUID postId, PostKind kind, String title, String bodyPreview, PostAuthor author,
        Instant createdAt, @Nullable Instant editedAt, boolean pinned, @Nullable PostSchedule schedule,
        long likeCount, long commentCount, boolean likedByMe, @Nullable PostCategory category) {
}
