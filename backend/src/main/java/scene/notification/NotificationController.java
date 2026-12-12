package scene.notification;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import scene.common.security.SceneAuthentication;

/** 내 알림함 · 이 기기의 푸시 등록 (FN-6 · 34) */
@RestController
class NotificationController {

    private final NotificationQueryService notifications;
    private final PushDeviceService devices;

    NotificationController(NotificationQueryService notifications, PushDeviceService devices) {
        this.notifications = notifications;
        this.devices = devices;
    }

    @GetMapping("/me/notifications")
    NotificationQueryService.NotificationPage list(SceneAuthentication user, @RequestParam(required = false) @Nullable String cursor) {
        return notifications.list(user.userId(), cursor);
    }

    /** 알림함을 열 때 맨 위 알림 ID로 부른다 */
    @PostMapping("/me/notifications/read")
    ResponseEntity<Void> read(SceneAuthentication user, @Valid @RequestBody NotificationReadRequest body) {
        notifications.readUpTo(user.userId(), body.upTo());
        return ResponseEntity.noContent().build();
    }

    /** 앱을 열 때마다 (토큰이 바뀌면 갱신). 지금 로그인 세션의 기기로 */
    @PutMapping("/me/push-device")
    ResponseEntity<Void> register(SceneAuthentication user, @Valid @RequestBody PushDeviceRequest body) {
        devices.register(user.sessionId(), body.token(), body.platform());
        return ResponseEntity.noContent().build();
    }

    /** 폰 알림 권한이 꺼진 것을 앱이 알았을 때. 없어도 204 */
    @DeleteMapping("/me/push-device")
    ResponseEntity<Void> unregister(SceneAuthentication user) {
        devices.unregister(user.sessionId());
        return ResponseEntity.noContent().build();
    }

    record NotificationReadRequest(@NotNull UUID upTo) {
    }

    record PushDeviceRequest(
            @NotNull @Size(max = 200) @Pattern(regexp = "ExponentPushToken\\[[A-Za-z0-9_-]+\\]") String token,
            @NotNull PushDeviceService.Platform platform) {
    }
}
