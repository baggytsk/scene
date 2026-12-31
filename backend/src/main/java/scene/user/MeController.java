package scene.user;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import scene.common.code.Genre;
import scene.common.moderation.CleanText;
import scene.common.security.SceneAuthentication;

/**
 * 내 정보. 보기는 정지 · 탈퇴 대기 본인도, 고치기는 활동 회원만 (경로 규칙).
 * 프로필은 수정 화면이 늘 세 칸을 함께 보낸다: 빈 칸 = 없음.
 */
@RestController
class MeController {

    private final MeService me;
    private final NicknameChecks nicknames;

    MeController(MeService me, NicknameChecks nicknames) {
        this.me = me;
        this.nicknames = nicknames;
    }

    @GetMapping("/me")
    MeService.Me me(SceneAuthentication user) {
        return me.view(user);
    }

    @PutMapping("/me/profile")
    MeService.Me updateProfile(SceneAuthentication user, @Valid @RequestBody ProfileRequest body) {
        return me.updateProfile(user, body.nickname(), body.bio(), body.photoId());
    }

    /** 적는 동안 미리 보기. 규칙에 안 맞으면 400 */
    @GetMapping("/me/nickname-check")
    NicknameChecks.NicknameCheck checkNickname(SceneAuthentication user, @RequestParam @Nickname @CleanText String nickname) {
        return nicknames.check("user:" + user.userId(), user.userId(), nickname);
    }

    @PutMapping("/me/real-name")
    MeService.Me enterRealName(SceneAuthentication user, @Valid @RequestBody RealNameRequest body) {
        return me.enterRealName(user, body.realName());
    }

    @PutMapping("/me/position")
    MeService.Me updatePosition(SceneAuthentication user, @Valid @RequestBody PositionRequest body) {
        return me.updatePosition(user, new UserPositions.Position(body.danceMajor(), body.joinedYear(), body.genres()));
    }

    @PutMapping("/me/settings")
    MeService.Me updateSettings(SceneAuthentication user, @Valid @RequestBody MeSettingsRequest body) {
        return me.updateSettings(user, body.pushEnabled());
    }

    /** 비운 칸은 안 적음. 연도가 올해보다 뒤인지는 서비스가 본다 */
    record PositionRequest(@Nullable Boolean danceMajor, @Nullable @Min(1980) @Max(2100) Integer joinedYear,
            @NotNull @Size(max = UserPositions.MAX_GENRES) List<@NotNull Genre> genres) {
    }

    /** 앱의 알림 설정 (웹은 푸시가 없어 이 칸을 쓰지 않는다) */
    record MeSettingsRequest(@NotNull Boolean pushEnabled) {
    }

    /** 닉네임을 비우면 지금 닉네임을 그대로 둔다 (바꿀 수 없는 동안 소개 · 사진만 고칠 때) */
    record ProfileRequest(@Nullable @Nickname @CleanText String nickname, @Nullable @Size(max = 30) @CleanText String bio,
            @Nullable UUID photoId) {

        ProfileRequest {
            nickname = ProfileText.clean(nickname);
            bio = ProfileText.clean(bio);
        }
    }

    record RealNameRequest(@NotNull @RealName String realName) {

        RealNameRequest {
            realName = ProfileText.clean(realName);
        }
    }
}
