package scene.club;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import scene.common.moderation.CleanText;
import scene.common.security.SceneAuthentication;
import scene.user.ProfileText;

/** 서비스 관리자의 소유권 복구 (FN-51) · 동아리 이름 바로잡기. 경로 규칙과 서비스 메서드 검사 둘 다 */
@RestController
class OwnerRecoveryController {

    private final OwnerRecoveryService recovery;
    private final ClubNameService names;

    OwnerRecoveryController(OwnerRecoveryService recovery, ClubNameService names) {
        this.recovery = recovery;
        this.names = names;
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

    /** 지금 이름과 최근 바꾼 기록 5번 */
    @GetMapping("/admin/clubs/{clubId}/name")
    ClubNameService.ClubNames clubNames(@PathVariable UUID clubId) {
        return names.recent(clubId);
    }

    @PutMapping("/admin/clubs/{clubId}/name")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void forceName(SceneAuthentication user, @PathVariable UUID clubId, @Valid @RequestBody ForceNameRequest body) {
        names.force(clubId, user.userId(), body.name(), body.seenName(), body.reason());
    }

    /** @param seenName 화면에서 본 지금 이름 */
    record ForceNameRequest(@NotNull @Pattern(regexp = ClubController.NAME) @CleanText String name,
            @NotNull String seenName, @NotNull @Size(min = 1, max = 200) @CleanText String reason) {

        ForceNameRequest {
            name = ProfileText.clean(name);
            reason = ProfileText.clean(reason);
        }
    }

    record OwnerRecoveryRequest(@NotNull UUID newOwnerId, @NotNull UUID currentOwnerId,
            @NotNull @Size(min = 1, max = 200) @CleanText String reason) {

        OwnerRecoveryRequest {
            reason = ProfileText.clean(reason);
        }
    }
}
