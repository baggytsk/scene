package scene.admin;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.text.Normalizer;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import scene.common.security.SceneAuthentication;

/** 서비스 관리자 목록 · 추가 · 빼기 (FN-51). 경로 규칙과 서비스 메서드 검사 둘 다 */
@RestController
class ServiceAdminController {

    private final ServiceAdmins admins;

    ServiceAdminController(ServiceAdmins admins) {
        this.admins = admins;
    }

    @GetMapping("/admin/admins")
    ServiceAdmins.ServiceAdminList listAdmins() {
        return admins.list();
    }

    @GetMapping("/admin/admins/candidate")
    ServiceAdmins.ServiceAdminCandidate adminCandidate(@RequestParam @NotBlank @Size(max = 50) String nickname) {
        return admins.candidate(Normalizer.normalize(nickname.strip(), Normalizer.Form.NFC));
    }

    @PostMapping("/admin/admins")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void grantAdmin(SceneAuthentication user, @Valid @RequestBody ServiceAdminRequest body) {
        admins.grant(user.userId(), body.userId());
    }

    @DeleteMapping("/admin/admins/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revokeAdmin(SceneAuthentication user, @PathVariable UUID userId) {
        admins.revoke(user.userId(), userId);
    }

    record ServiceAdminRequest(@NotNull UUID userId) {
    }
}
