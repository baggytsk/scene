package scene.activity;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import scene.common.security.SceneAuthentication;

@RestController
class ClubActivityController {

    private final ClubActivityService activities;

    ClubActivityController(ClubActivityService activities) {
        this.activities = activities;
    }

    /** 내 활동. 지금 활동 부원인 동아리만, 최근 가입순 ({@code GET /me/clubs}와 같은 순서) */
    @GetMapping("/me/club-activity")
    ClubActivityService.ClubActivities myClubActivity(SceneAuthentication user) {
        return activities.mine(user.userId());
    }
}
