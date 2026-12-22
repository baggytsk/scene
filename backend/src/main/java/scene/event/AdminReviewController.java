package scene.event;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import scene.common.security.SceneAuthentication;
import scene.user.ProfileText;

/** 서비스 관리자의 행사 검수 (FN-51). 경로 규칙 {@code /admin/**}과 서비스 메서드 검사 둘 다 */
@RestController
class AdminReviewController {

    private final EventReviewService reviews;

    AdminReviewController(EventReviewService reviews) {
        this.reviews = reviews;
    }

    /** 대기: 오래된 순 · 처리: 최근 순, 20개 */
    @GetMapping("/admin/reviews")
    EventReviewService.ReviewPage list(@RequestParam EventReviewService.Filter status,
            @RequestParam(required = false) @Nullable @Size(max = 64) String cursor) {
        return reviews.list(status, cursor);
    }

    /** {@code version}은 관리자가 본 회차 판 (새 행사는 상세의 {@code manage.review.version}) */
    @PostMapping("/admin/reviews/{reviewId}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void approve(SceneAuthentication user, @PathVariable UUID reviewId, @Valid @RequestBody ReviewApproveRequest body) {
        reviews.approve(reviewId, user.userId(), body.version());
    }

    @PostMapping("/admin/reviews/{reviewId}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reject(SceneAuthentication user, @PathVariable UUID reviewId, @Valid @RequestBody ReviewRejectRequest body) {
        reviews.reject(reviewId, user.userId(), body.version(), body.reason());
    }

    record ReviewApproveRequest(@NotNull Integer version) {
    }

    /** 사유 1~500자 (비우면 반려할 수 없다) */
    record ReviewRejectRequest(@NotNull Integer version, @NotBlank @Size(max = 500) String reason) {

        ReviewRejectRequest {
            reason = ProfileText.clean(reason);
        }
    }
}
