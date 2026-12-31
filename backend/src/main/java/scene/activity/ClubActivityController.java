package scene.activity;

import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import scene.common.security.SceneAuthentication;

@RestController
class ClubActivityController {

    private final ClubActivityService activities;
    private final LikedCommentsService likedComments;

    ClubActivityController(ClubActivityService activities, LikedCommentsService likedComments) {
        this.activities = activities;
        this.likedComments = likedComments;
    }

    /** 내 활동. 지금 활동 부원인 동아리만, 최근 가입순 ({@code GET /me/clubs}와 같은 순서) */
    @GetMapping("/me/club-activity")
    ClubActivityService.ClubActivities myClubActivity(SceneAuthentication user) {
        return activities.mine(user.userId());
    }

    /** 좋아요한 댓글. 게시판 댓글과 행사 댓글을 좋아요한 최신순으로 합쳐 20개씩 */
    @GetMapping("/me/liked-comments")
    LikedCommentsService.LikedComments myLikedComments(SceneAuthentication user,
            @RequestParam(required = false) @Nullable @Size(max = 64) String cursor) {
        return likedComments.mine(user.userId(), cursor);
    }
}
