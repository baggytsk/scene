package scene.club;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import scene.common.code.Genre;
import scene.common.code.Region;

/**
 * 동아리 미리보기 (FN-22): 공개 정보 + 활동 부원 수 + 내 가입 상태.
 * {@code allGenres}는 {@link ClubSummary}와 같다.
 * {@code shareUrl}은 공유 링크 (설정이 없으면 비움). {@code myMembership}은 로그인했고 신청 대기 · 활동일 때만 있다. 끝난 멤버십의 이유는 싣지 않는다.
 */
public record ClubPreview(UUID clubId, ClubType type, String name, ClubView.@Nullable SchoolRef school,
        Region region, List<Genre> genres, boolean allGenres, @Nullable String intro, boolean recruiting, JoinPolicy joinPolicy,
        ClubView.@Nullable Cover coverPhoto, Instant createdAt, int memberCount,
        @Nullable MyMembership myMembership, @Nullable String shareUrl,
        List<PracticeTime> practiceTimes) {

    /**
     * 내 가입 상태. 활동일 때만 소유자 여부 · 역할 · 권한(소유자는 모두)을 싣는다 — 앱이 관리 버튼을 보일지 정하는 데 쓴다.
     * 서버는 요청마다 따로 검사한다. {@code nickname} · {@code bio} · 사진(곧 만료되는 주소)은 이 동아리 칸 그대로(비었으면 없음, 전역 값을 합치지 않음) —
     * 내 동아리 프로필 화면이 비워 둔 상태를 알 수 있게. {@code appliedAt}은 신청 대기일 때만.
     */
    public record MyMembership(MembershipStatus status, boolean owner,
            MembershipQueryService.@Nullable RoleRef role, @Nullable List<ClubPermission> permissions,
            @Nullable String nickname, @Nullable String bio, @Nullable String profilePhotoThumbUrl,
            @Nullable Instant appliedAt) {
    }
}
