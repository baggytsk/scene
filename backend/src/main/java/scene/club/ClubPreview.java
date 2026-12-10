package scene.club;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import scene.common.code.Genre;
import scene.common.code.Region;

/**
 * 동아리 미리보기 (FN-22): 공개 정보 + 활동 부원 수 + 내 가입 상태.
 * {@code myMembership}은 로그인했고 신청 대기 · 활동일 때만 있다. 끝난 멤버십의 이유는 싣지 않는다.
 */
public record ClubPreview(UUID clubId, ClubType type, String name, ClubView.@Nullable SchoolRef school,
        Region region, List<Genre> genres, @Nullable String intro, boolean recruiting, JoinPolicy joinPolicy,
        ClubView.@Nullable Cover coverPhoto, Instant createdAt, int memberCount,
        @Nullable MyMembership myMembership) {

    public record MyMembership(MembershipStatus status) {
    }
}
