package scene.admin;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import scene.event.EventReviewService;
import scene.report.ReportHandlingService;

/** 프로필의 관리자 줄에 붙는 기다리는 건수 */
@RestController
class PendingCountsController {

    private final EventReviewService reviews;
    private final ReportHandlingService reports;

    PendingCountsController(EventReviewService reviews, ReportHandlingService reports) {
        this.reviews = reviews;
        this.reports = reports;
    }

    @GetMapping("/admin/pending-counts")
    PendingCounts pendingCounts() {
        return new PendingCounts(reviews.pendingCount(), reports.pendingCount());
    }

    record PendingCounts(int reviews, int reports) {
    }
}
