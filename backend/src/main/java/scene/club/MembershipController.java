package scene.club;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import scene.common.moderation.CleanText;
import scene.common.security.SceneAuthentication;
import scene.user.Nickname;
import scene.user.ProfileText;
import scene.user.RealName;

/** 가입 신청 · 승인 · 거절 (FN-68 · 63) · 나가기 · 강퇴 (FN-2) · 내 동아리 */
@RestController
class MembershipController {

    private final MembershipService memberships;
    private final MembershipQueryService query;

    MembershipController(MembershipService memberships, MembershipQueryService query) {
        this.memberships = memberships;
        this.query = query;
    }

    @GetMapping("/me/clubs")
    MembershipQueryService.Items<MembershipQueryService.MyClub> myClubs(SceneAuthentication user) {
        return query.myClubs(user.userId());
    }

    /** 실명이 회원 정보에 없으면 필수. 닉네임 · 소개는 비우면 예전 동아리 값(없으면 전역 값). 동의는 필수 */
    @PostMapping("/clubs/{clubId}/applications")
    @ResponseStatus(HttpStatus.CREATED)
    ApplyResponse apply(SceneAuthentication user, @PathVariable UUID clubId, @Valid @RequestBody ApplyRequest body) {
        return new ApplyResponse(memberships.apply(clubId, user.userId(),
                new MembershipService.Application(body.realName(), body.nickname(), body.bio(), body.reason())));
    }

    @DeleteMapping("/clubs/{clubId}/applications/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancel(SceneAuthentication user, @PathVariable UUID clubId) {
        memberships.cancel(clubId, user.userId());
    }

    @GetMapping("/clubs/{clubId}/applications")
    MembershipQueryService.Items<MembershipQueryService.Applicant> applications(@PathVariable UUID clubId) {
        return query.applications(clubId);
    }

    @PostMapping("/clubs/{clubId}/applications/{userId}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void approve(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID userId) {
        memberships.approve(clubId, user.userId(), userId);
    }

    /** 사유는 선택 */
    @PostMapping("/clubs/{clubId}/applications/{userId}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reject(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID userId,
            @Valid @RequestBody(required = false) @Nullable RejectRequest body) {
        memberships.reject(clubId, user.userId(), userId, body == null ? null : body.reason());
    }

    @DeleteMapping("/clubs/{clubId}/members/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void leave(SceneAuthentication user, @PathVariable UUID clubId) {
        memberships.leave(clubId, user.userId());
    }

    @DeleteMapping("/clubs/{clubId}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void kick(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID userId) {
        memberships.kick(clubId, user.userId(), userId);
    }

    record ApplyRequest(@Nullable @RealName String realName, @Nullable @Nickname @CleanText String nickname,
            @Nullable @Size(max = 30) @CleanText String bio, @Nullable @Size(max = 100) String reason,
            @NotNull @AssertTrue Boolean agreed) {

        ApplyRequest {
            realName = ProfileText.clean(realName);
            nickname = ProfileText.clean(nickname);
            bio = ProfileText.clean(bio);
            reason = ProfileText.clean(reason);
        }
    }

    record ApplyResponse(MembershipStatus status) {
    }

    record RejectRequest(@Nullable @Size(max = 200) String reason) {

        RejectRequest {
            reason = ProfileText.clean(reason);
        }
    }
}
