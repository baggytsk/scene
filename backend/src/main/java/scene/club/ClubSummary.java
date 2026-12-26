package scene.club;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import scene.common.code.Genre;
import scene.common.code.Region;

/**
 * 동아리 찾기 목록의 한 줄 (FN-22). 소개는 앞부분만, 전체는 미리보기에서.
 *
 * @param lastActiveAt 마지막 활동. 언제나 있지만, 되돌린 서버에는 없어 앱이 없을 때를 다루게 선택으로 둔다
 */
public record ClubSummary(UUID clubId, ClubType type, String name, ClubView.@Nullable SchoolRef school,
        Region region, List<Genre> genres, boolean recruiting, ClubView.@Nullable Cover coverPhoto,
        int memberCount, @Nullable String intro, @Nullable Instant lastActiveAt) {

    /** 한 페이지. 다음이 없으면 {@code nextCursor}가 비어 있다. {@code total}은 조건에 맞는 동아리 수 (첫 페이지에만) */
    public record Page(List<ClubSummary> items, @Nullable String nextCursor, @Nullable Integer total) {
    }
}
