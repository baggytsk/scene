package scene.metrics;

import java.time.LocalDate;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import scene.common.security.SceneAuthentication;

/** 행사 조회 세기(공개)와 주간 숫자(서비스 관리자) (FN-65) */
@RestController
class MetricsController {

    /** 화면까지 실행하는 검색 로봇 · 검사 도구. 미리보기 봇은 화면을 실행하지 않아 여기까지 오지 않는다 */
    private static final Pattern ROBOT = Pattern.compile("bot|crawl|spider|slurp|headless|lighthouse",
            Pattern.CASE_INSENSITIVE);

    private final EventViewStats stats;
    private final WeeklyMetrics metrics;

    MetricsController(EventViewStats stats, WeeklyMetrics metrics) {
        this.stats = stats;
        this.metrics = metrics;
    }

    /** 행사 화면을 열었다. 셀 수 없는 행사여도 204 */
    @PostMapping("/events/{eventId}/views")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void eventViewed(@Nullable SceneAuthentication user, @PathVariable UUID eventId,
            @RequestHeader(name = HttpHeaders.USER_AGENT, required = false) @Nullable String agent) {
        if (!robot(agent)) {
            stats.viewed(eventId, user);
        }
    }

    /** 앱 밖 신청 주소로 나갔다 */
    @PostMapping("/events/{eventId}/link-opens")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void eventLinkOpened(@Nullable SceneAuthentication user, @PathVariable UUID eventId,
            @RequestHeader(name = HttpHeaders.USER_AGENT, required = false) @Nullable String agent) {
        if (!robot(agent)) {
            stats.linkOpened(eventId, user);
        }
    }

    /** {@code week}는 월요일. 비우면 이번 주 */
    @GetMapping("/admin/metrics")
    WeeklyMetrics.WeeklyReport weeklyMetrics(@RequestParam(required = false) @Nullable LocalDate week) {
        return metrics.report(week);
    }

    private static boolean robot(@Nullable String agent) {
        return agent != null && ROBOT.matcher(agent).find();
    }
}
