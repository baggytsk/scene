package scene.board;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * 게시판 한 페이지.
 *
 * @param pinned 고정 공지 (고정 최신순, 최대 3). 커서 없는 첫 페이지에만 있고 그 밖에는 빈 목록.
 *               고정 공지는 {@code items}에도 그대로 나온다. 동아리 홈 요약도 이것을 쓴다
 */
public record PostPage(List<PostSummary> pinned, List<PostSummary> items, @Nullable String nextCursor) {
}
