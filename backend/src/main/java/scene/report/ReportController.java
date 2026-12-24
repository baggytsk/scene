package scene.report;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import scene.common.security.SceneAuthentication;
import scene.user.ProfileText;

/** 신고 접수 (FN-7) */
@RestController
class ReportController {

    private final ReportService reports;

    ReportController(ReportService reports) {
        this.reports = reports;
    }

    /** 볼 수 없거나 지워진 대상은 404, 이미 신고해 처리를 기다리면 409 */
    @PostMapping("/reports")
    @ResponseStatus(HttpStatus.CREATED)
    void report(SceneAuthentication user, @Valid @RequestBody ReportRequest body) {
        reports.report(user.userId(), new ReportService.NewReport(body.targetType(), body.targetId(), body.clubId(),
                body.reason(), body.detail()));
    }

    /**
     * @param clubId 회원을 부원 목록에서 신고할 때만
     * @param detail 기타면 필수
     */
    record ReportRequest(@NotNull ReportTargetType targetType, @NotNull UUID targetId, @Nullable UUID clubId,
            @NotNull ReportReason reason, @Nullable @Size(max = 500) String detail) {

        ReportRequest {
            detail = ProfileText.clean(detail);
        }
    }
}
