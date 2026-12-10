package scene.club;

import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import scene.common.code.Genre;
import scene.common.code.Region;

/** 동아리 찾기 목록의 한 줄 (FN-22). 소개는 미리보기에서 */
public record ClubSummary(UUID clubId, ClubType type, String name, ClubView.@Nullable SchoolRef school,
        Region region, List<Genre> genres, boolean recruiting, ClubView.@Nullable Cover coverPhoto,
        int memberCount) {

    /** 한 페이지. 다음이 없으면 {@code nextCursor}가 비어 있다 */
    public record Page(List<ClubSummary> items, @Nullable String nextCursor) {
    }
}
