package scene.notice;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import scene.common.moderation.CleanText;
import scene.common.security.SceneAuthentication;
import scene.user.ProfileText;

/** 서비스 공지 (FN-51 · FN-6 전체 공지). 읽기는 로그인 전에도 */
@RestController
class ServiceNoticeController {

    private final ServiceNotices notices;

    ServiceNoticeController(ServiceNotices notices) {
        this.notices = notices;
    }

    @GetMapping("/notices")
    ServiceNotices.ServiceNoticePage list(@RequestParam(required = false) @Nullable @Size(max = 64) String cursor) {
        return notices.list(cursor);
    }

    @GetMapping("/notices/{noticeId}")
    ServiceNotices.ServiceNotice detail(@PathVariable UUID noticeId) {
        return notices.get(noticeId);
    }

    @PostMapping("/admin/notices")
    ResponseEntity<ServiceNotices.ServiceNotice> publish(SceneAuthentication user,
            @Valid @RequestBody NewServiceNoticeRequest body) {
        ServiceNotices.ServiceNotice created = notices.publish(user.userId(), body.title(), body.body(), body.important());
        return ResponseEntity.created(URI.create("/notices/" + created.noticeId())).body(created);
    }

    /** 일반 공지만. 중요 공지는 409 */
    @PutMapping("/admin/notices/{noticeId}")
    ServiceNotices.ServiceNotice edit(SceneAuthentication user, @PathVariable UUID noticeId,
            @Valid @RequestBody ServiceNoticeEditRequest body) {
        return notices.edit(user.userId(), noticeId, body.title(), body.body());
    }

    @DeleteMapping("/admin/notices/{noticeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(SceneAuthentication user, @PathVariable UUID noticeId) {
        notices.remove(user.userId(), noticeId);
    }

    /** 제목 1~100자 · 본문 1~5000자 (동아리 글과 같음) */
    record NewServiceNoticeRequest(@NotNull @Pattern(regexp = "[^\\p{Cntrl}]{1,100}") @CleanText String title,
            @NotNull @Size(min = 1, max = 5000) @CleanText String body, @NotNull Boolean important) {

        NewServiceNoticeRequest {
            title = ProfileText.clean(title);
            body = ProfileText.clean(body);
        }
    }

    record ServiceNoticeEditRequest(@NotNull @Pattern(regexp = "[^\\p{Cntrl}]{1,100}") @CleanText String title,
            @NotNull @Size(min = 1, max = 5000) @CleanText String body) {

        ServiceNoticeEditRequest {
            title = ProfileText.clean(title);
            body = ProfileText.clean(body);
        }
    }
}
