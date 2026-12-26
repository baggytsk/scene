package scene.board;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** 글 하나 (본문 전체). {@code category}는 동아리가 정한 카테고리이고 일반과 공지는 빈 값 */
public record PostDetail(UUID postId, PostKind kind, String title, String body, PostAuthor author,
        Instant createdAt, @Nullable Instant editedAt, boolean pinned, @Nullable PostSchedule schedule,
        long likeCount, long commentCount, boolean likedByMe, List<Photo> photos,
        @Nullable PostCategory category) {

    /** 붙인 사진, 올린 순서. 주소는 최대 12분 뒤 만료된다 (글을 다시 받으면 새 주소) */
    public record Photo(UUID photoId, String url, String thumbnailUrl) {
    }
}
