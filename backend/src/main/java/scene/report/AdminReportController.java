package scene.report;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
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

/** 서비스 관리자의 신고 처리 · 정지 풀기 (FN-51). 경로 규칙과 서비스 메서드 검사 둘 다 */
@RestController
class AdminReportController {

    private final ReportHandlingService reports;
    private final Suspensions suspensions;

    AdminReportController(ReportHandlingService reports, Suspensions suspensions) {
        this.reports = reports;
        this.suspensions = suspensions;
    }

    /** 대기: 오래된 순 · 처리: 최근 순, 20개 */
    @GetMapping("/admin/reports")
    ReportHandlingService.ReportPage listReports(@RequestParam ReportHandlingService.ReportFilter status,
            @RequestParam(required = false) @Nullable @Size(max = 64) String cursor) {
        return reports.list(status, cursor);
    }

    @GetMapping("/admin/reports/{reportId}")
    ReportHandlingService.ReportDetail reportDetail(@PathVariable UUID reportId) {
        return reports.detail(reportId);
    }

    @PostMapping("/admin/reports/{reportId}/resolve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resolveReport(SceneAuthentication user, @PathVariable UUID reportId,
            @Valid @RequestBody ReportResolveRequest body) {
        reports.resolve(reportId, user.userId(), body.removeContent(), body.suspension());
    }

    @PostMapping("/admin/reports/{reportId}/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void dismissReport(SceneAuthentication user, @PathVariable UUID reportId) {
        reports.dismiss(reportId, user.userId());
    }

    /** 이미 풀린 정지면 그대로 */
    @DeleteMapping("/admin/suspensions/{suspensionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void liftSuspension(SceneAuthentication user, @PathVariable UUID suspensionId) {
        suspensions.lift(suspensionId, user.userId());
    }

    record ReportResolveRequest(@NotNull Boolean removeContent, @Nullable SuspensionLength suspension) {
    }
}
