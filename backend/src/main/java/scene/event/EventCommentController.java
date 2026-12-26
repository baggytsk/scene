package scene.event;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import scene.common.moderation.CleanText;
import scene.common.security.SceneAuthentication;
import scene.user.ProfileText;

/** 행사 좋아요 · 스크랩 · 댓글 · 답글 · 댓글 좋아요 (FN-69) */
@RestController
class EventCommentController {

    private final EventCommentService comments;

    EventCommentController(EventCommentService comments) {
        this.comments = comments;
    }

    /** 공개 행사만 (취소 409). 멱등 */
    @PutMapping("/events/{eventId}/like")
    ResponseEntity<Void> like(SceneAuthentication user, @PathVariable UUID eventId) {
        comments.like(eventId, user.userId());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/events/{eventId}/like")
    ResponseEntity<Void> unlike(SceneAuthentication user, @PathVariable UUID eventId) {
        comments.unlike(eventId, user.userId());
        return ResponseEntity.noContent().build();
    }

    /** 나만 보는 모음. 공개 행사만 (취소 409). 멱등 */
    @PutMapping("/events/{eventId}/scrap")
    ResponseEntity<Void> scrap(SceneAuthentication user, @PathVariable UUID eventId) {
        comments.scrap(eventId, user.userId());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/events/{eventId}/scrap")
    ResponseEntity<Void> unscrap(SceneAuthentication user, @PathVariable UUID eventId) {
        comments.unscrap(eventId, user.userId());
        return ResponseEntity.noContent().build();
    }

    /** '내가 신청했어요': 외부 신청 행사에 나만 보는 표시 (외부 신청이 아니거나 취소됐거나 끝났으면 409). 멱등 */
    @PutMapping("/events/{eventId}/applied-mark")
    ResponseEntity<Void> markApplied(SceneAuthentication user, @PathVariable UUID eventId) {
        comments.markApplied(eventId, user.userId());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/events/{eventId}/applied-mark")
    ResponseEntity<Void> unmarkApplied(SceneAuthentication user, @PathVariable UUID eventId) {
        comments.unmarkApplied(eventId, user.userId());
        return ResponseEntity.noContent().build();
    }

    /** 공개: 댓글 전체, 만든 순, 답글은 부모 밑 */
    @GetMapping("/events/{eventId}/comments")
    ResponseEntity<EventCommentView.EventComments> list(@Nullable SceneAuthentication user, @PathVariable UUID eventId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(comments.comments(eventId, user));
    }

    /** 공개 행사에만 (취소 409). 답글은 한 단계 */
    @PostMapping("/events/{eventId}/comments")
    ResponseEntity<EventCommentView> create(SceneAuthentication user, @PathVariable UUID eventId,
            @Valid @RequestBody EventCommentRequest body) {
        EventCommentView created = comments.create(eventId, user.userId(), body.body(), body.parentId());
        return ResponseEntity.created(URI.create("/events/" + eventId + "/comments/" + created.commentId()))
                .body(created);
    }

    /** 작성자만 */
    @DeleteMapping("/events/{eventId}/comments/{commentId}")
    ResponseEntity<Void> delete(SceneAuthentication user, @PathVariable UUID eventId, @PathVariable UUID commentId) {
        comments.delete(eventId, user.userId(), commentId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/events/{eventId}/comments/{commentId}/like")
    ResponseEntity<Void> likeComment(SceneAuthentication user, @PathVariable UUID eventId,
            @PathVariable UUID commentId) {
        comments.likeComment(eventId, user.userId(), commentId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/events/{eventId}/comments/{commentId}/like")
    ResponseEntity<Void> unlikeComment(SceneAuthentication user, @PathVariable UUID eventId,
            @PathVariable UUID commentId) {
        comments.unlikeComment(eventId, user.userId(), commentId);
        return ResponseEntity.noContent().build();
    }

    /** 본문은 NFC · 앞뒤 공백 정리 뒤 1~1000자 */
    record EventCommentRequest(@NotNull @Size(min = 1, max = 1000) @CleanText String body, @Nullable UUID parentId) {

        EventCommentRequest {
            body = ProfileText.clean(body);
        }
    }
}
