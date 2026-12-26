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
import org.springframework.web.bind.annotation.PathVariable;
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
    private final NotificationChoices choices;

    NotificationController(NotificationQueryService notifications, PushDeviceService devices,
            NotificationChoices choices) {
        this.notifications = notifications;
        this.devices = devices;
        this.choices = choices;
    }

    @GetMapping("/me/notifications")
    NotificationQueryService.NotificationPage list(SceneAuthentication user, @RequestParam(required = false) @Nullable String cursor) {
        return notifications.list(user.userId(), cursor);
    }

    /** 누르거나 푸시로 연 알림 하나 */
    @PostMapping("/me/notifications/{notificationId}/read")
    ResponseEntity<Void> readOne(SceneAuthentication user, @PathVariable UUID notificationId) {
        notifications.readOne(user.userId(), notificationId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me/notification-settings")
    NotificationChoices.NotificationSettings settings(SceneAuthentication user) {
        return choices.settings(user.userId());
    }

    /** 종류 하나만 바꾼다. 통째로 바꾸면 이 칸을 모르는 옛 앱이 다른 종류의 선택을 지운다 */
    @PutMapping("/me/notification-settings/{category}")
    NotificationChoices.NotificationSettings choose(SceneAuthentication user, @PathVariable NotificationCategory category,
            @Valid @RequestBody NotificationChoiceRequest body) {
        choices.choose(user.userId(), category, body.enabled());
        return choices.settings(user.userId());
    }

    /** 모두 읽음. 보고 있던 목록의 맨 위 알림 ID로 부른다 (옛 앱은 알림함을 열 때) */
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

    record NotificationChoiceRequest(@NotNull Boolean enabled) {
    }

    record NotificationReadRequest(@NotNull UUID upTo) {
    }

    record PushDeviceRequest(
            @NotNull @Size(max = 200) @Pattern(regexp = "ExponentPushToken\\[[A-Za-z0-9_-]+\\]") String token,
            @NotNull PushDeviceService.Platform platform) {
    }
}
