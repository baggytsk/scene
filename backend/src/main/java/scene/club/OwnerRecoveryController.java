package scene.club;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import scene.common.moderation.CleanText;
import scene.common.security.SceneAuthentication;
import scene.user.ProfileText;

/** 서비스 관리자의 소유권 복구 (FN-51). 경로 규칙과 서비스 메서드 검사 둘 다 */
@RestController
class OwnerRecoveryController {

    private final OwnerRecoveryService recovery;

    OwnerRecoveryController(OwnerRecoveryService recovery) {
        this.recovery = recovery;
    }

    /** 지금 소유자와 고를 수 있는 사람 */
    @GetMapping("/admin/clubs/{clubId}/owner-recovery")
    OwnerRecoveryService.OwnerRecovery ownerRecovery(@PathVariable UUID clubId) {
        return recovery.view(clubId);
    }

    @PostMapping("/admin/clubs/{clubId}/owner-recovery")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void recoverOwner(SceneAuthentication user, @PathVariable UUID clubId, @Valid @RequestBody OwnerRecoveryRequest body) {
        recovery.recover(clubId, user.userId(), body.newOwnerId(), body.currentOwnerId(), body.reason());
    }

    record OwnerRecoveryRequest(@NotNull UUID newOwnerId, @NotNull UUID currentOwnerId,
            @NotNull @Size(min = 1, max = 200) @CleanText String reason) {

        OwnerRecoveryRequest {
            reason = ProfileText.clean(reason);
        }
    }
}
