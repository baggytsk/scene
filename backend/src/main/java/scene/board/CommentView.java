package scene.board;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * 댓글 하나. 지운 댓글은 답글이 있을 때만 남고 {@code deleted}가 참, 본문 · 작성자는 비어 있다 ("삭제된 댓글입니다").
 *
 * @param replies 답글 (만든 순). 답글의 {@code replies}는 늘 빈 목록
 */
public record CommentView(UUID commentId, @Nullable String body, @Nullable PostAuthor author, Instant createdAt,
        boolean deleted, long likeCount, boolean likedByMe, List<CommentView> replies) {
}
