package scene.board;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** 게시판의 작은 목록 응답들 */
public final class BoardLists {

    private BoardLists() {
    }

    /** 글의 댓글 전체 (만든 순, 답글은 부모 밑에) */
    public record Comments(List<CommentView> items) {
    }

    /** 다가오는 일정 (시작순) */
    public record Schedules(List<ScheduleItem> items) {
    }

    public record ScheduleItem(UUID postId, String title, PostSchedule schedule) {
    }

    /** 내 글 활동 한 페이지 (글 최신순) */
    public record MyPosts(List<MyPost> items, @Nullable String nextCursor) {
    }

    public record MyPost(PostClub club, PostSummary post) {
    }

    /** 한 동아리에 단 내 댓글 한 페이지 (최신순) */
    public record MyComments(List<MyComment> items, @Nullable String nextCursor) {
    }

    public record MyComment(UUID commentId, String body, Instant createdAt, UUID postId, String postTitle) {
    }

    public record PostClub(UUID clubId, String name) {
    }
}
