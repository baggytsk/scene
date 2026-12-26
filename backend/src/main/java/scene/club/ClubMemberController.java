package scene.club;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import scene.common.moderation.CleanText;
import scene.common.security.SceneAuthentication;
import scene.user.Nickname;
import scene.user.ProfileText;

/** 부원 목록 · 내 동아리 프로필 · 동아리 삭제 (FN-2) */
@RestController
class ClubMemberController {

    private final ClubMemberService members;

    ClubMemberController(ClubMemberService members) {
        this.members = members;
    }

    /**
     * 활동 부원 전체. 찾기 · 역할 거르기는 앱이 한다. 실명은 부원 · 역할 관리 권한자에게만.
     *
     * @param invitable 예약에 함께하는 사람으로 넣을 수 있는 부원만 (나를 차단한 사람은 빠진다)
     */
    @GetMapping("/clubs/{clubId}/members")
    MembershipQueryService.Items<ClubMemberService.Member> list(SceneAuthentication user,
            @PathVariable UUID clubId, @RequestParam(defaultValue = "false") boolean invitable) {
        return members.members(clubId, user.userId(), invitable);
    }

    /** 닉네임 · 소개는 통째로(비우면 전역 값). 사진은 {@code photoId}로 바꾸고 {@code removePhoto}로 뺀다. 둘 다 없으면 그대로 */
    @PutMapping("/clubs/{clubId}/members/me/profile")
    ClubMemberService.Member updateProfile(SceneAuthentication user, @PathVariable UUID clubId,
            @Valid @RequestBody ClubProfileRequest body) {
        return members.updateMyProfile(clubId, user.userId(), body.nickname(), body.bio(), body.photoId(),
                Boolean.TRUE.equals(body.removePhoto()));
    }

    /** 본인이거나 부원 · 역할 관리 권한자. 비우면 지운다 */
    @PutMapping("/clubs/{clubId}/members/{userId}/cohort")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changeCohort(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID userId,
            @Valid @RequestBody CohortRequest body) {
        members.changeCohort(clubId, user.userId(), userId, body.cohort());
    }

    /** 소유자 혼자 남은 동아리만 */
    @DeleteMapping("/clubs/{clubId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(SceneAuthentication user, @PathVariable UUID clubId) {
        members.delete(clubId, user.userId());
    }

    record CohortRequest(@Nullable @Min(1) @Max(999) Integer cohort) {
    }

    record ClubProfileRequest(@Nullable @Nickname @CleanText String nickname, @Nullable @Size(max = 30) @CleanText String bio,
            @Nullable UUID photoId, @Nullable Boolean removePhoto) {

        ClubProfileRequest {
            nickname = ProfileText.clean(nickname);
            bio = ProfileText.clean(bio);
        }
    }
}
