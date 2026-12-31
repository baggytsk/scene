package scene.club;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import scene.common.code.Genre;
import scene.common.code.Region;

/** 동아리 공개 정보 (FN-22 미리보기에서 보이는 것). 부원 · 역할 · 내부 정보는 없다. {@code allGenres}는 {@link ClubSummary}와 같다 */
public record ClubView(UUID clubId, ClubType type, String name, @Nullable SchoolRef school, Region region,
        List<Genre> genres, boolean allGenres, @Nullable String intro, boolean recruiting, JoinPolicy joinPolicy,
        @Nullable Cover coverPhoto, Instant createdAt) {

    public record SchoolRef(UUID schoolId, String name) {
    }

    public record Cover(UUID photoId, String url, String thumbUrl) {
    }
}
