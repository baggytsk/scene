package scene.event;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * 행사 댓글 하나 (FN-69). 지운 댓글은 답글이 있을 때만 남고 {@code deleted}가 참, 본문 · 작성자는 비어 있다
 * ("삭제된 댓글입니다").
 *
 * 내가 차단한 사람의 댓글도 같은 방식으로 {@code blocked}가 참이다 ("차단한 회원의 댓글이에요").
 *
 * @param replies 답글 (만든 순). 답글의 {@code replies}는 늘 빈 목록
 */
public record EventCommentView(UUID commentId, @Nullable String body, @Nullable Author author, Instant createdAt,
        boolean deleted, boolean blocked, long likeCount, boolean likedByMe, List<EventCommentView> replies) {

    /**
     * 작성자. 실명 · 동아리 닉네임은 싣지 않는다 (전체 공개 공간). 탈퇴 대기 · 탈퇴 회원이면 {@code userId} ·
     * {@code nickname}이 비고 앱은 "(탈퇴한 회원)".
     *
     * @param host 쓸 때 행사 관리자였다 ('주최' 표시)
     */
    public record Author(@Nullable UUID userId, @Nullable String nickname, boolean host) {
    }

    /** 행사의 댓글 전체 */
    public record EventComments(List<EventCommentView> items) {
    }
}
