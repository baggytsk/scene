package scene.user;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import scene.common.moderation.CleanText;
import scene.common.security.SceneAuthentication;

/**
 * 내 정보. 보기는 정지 · 탈퇴 대기 본인도, 고치기는 활동 회원만 (경로 규칙).
 * 프로필은 수정 화면이 늘 세 칸을 함께 보낸다: 빈 칸 = 없음.
 */
@RestController
class MeController {

    private final MeService me;

    MeController(MeService me) {
        this.me = me;
    }

    @GetMapping("/me")
    MeService.Me me(SceneAuthentication user) {
        return me.view(user);
    }

    @PutMapping("/me/profile")
    MeService.Me updateProfile(SceneAuthentication user, @Valid @RequestBody ProfileRequest body) {
        return me.updateProfile(user, body.nickname(), body.bio(), body.photoId());
    }

    @PutMapping("/me/real-name")
    MeService.Me enterRealName(SceneAuthentication user, @Valid @RequestBody RealNameRequest body) {
        return me.enterRealName(user, body.realName());
    }

    @PutMapping("/me/settings")
    MeService.Me updateSettings(SceneAuthentication user, @Valid @RequestBody MeSettingsRequest body) {
        return me.updateSettings(user, body.pushEnabled());
    }

    /** 앱의 알림 설정 (웹은 푸시가 없어 이 칸을 쓰지 않는다) */
    record MeSettingsRequest(@NotNull Boolean pushEnabled) {
    }

    record ProfileRequest(@NotNull @Nickname @CleanText String nickname, @Nullable @Size(max = 30) @CleanText String bio,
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
