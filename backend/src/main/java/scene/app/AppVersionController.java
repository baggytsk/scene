package scene.app;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 강제 업데이트: 앱이 켤 때 자기 빌드 번호와 견준다. 설정이 비거나 이상하면 막지 않는다 */
@RestController
@EnableConfigurationProperties(AppVersionProperties.class)
class AppVersionController {

    private static final Logger log = LoggerFactory.getLogger(AppVersionController.class);

    private final MinimumVersion minimum;

    AppVersionController(AppVersionProperties properties) {
        this.minimum = new MinimumVersion(check("iOS", properties.ios()), check("Android", properties.android()));
    }

    /** 공개. 플랫폼 값이 비면 그 플랫폼은 막지 않는다 */
    @GetMapping("/app/minimum-version")
    ResponseEntity<MinimumVersion> minimumVersion() {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(minimum);
    }

    record MinimumVersion(@Nullable MinimumBuild ios, @Nullable MinimumBuild android) {
    }

    /** {@code minBuild}보다 낮은 빌드는 {@code updateUrl}에서 업데이트해야 쓸 수 있다 */
    record MinimumBuild(int minBuild, String updateUrl) {
    }

    /** 잘못 넣은 값으로 모두를 가두지 않는다: 받을 수 없는 번호거나 갈 곳이 없으면 막지 않고 기록만 남긴다 */
    static @Nullable MinimumBuild check(String platform, AppVersionProperties.@Nullable Platform p) {
        if (p == null || p.minBuild() == null || p.minBuild().isBlank()) {
            return null;
        }
        Integer min = number(p.minBuild());
        Integer latest = number(p.latestBuild());
        String url = p.updateUrl() == null ? "" : p.updateUrl().trim();
        if (min == null || latest == null || min > latest || !url.startsWith("https://")) {
            log.error("강제 업데이트 {} 설정이 이상해 막지 않는다: 최소 {} · 최근 {} · 주소 {}", platform, p.minBuild(), p.latestBuild(),
                    url.isEmpty() ? "없음" : url);
            return null;
        }
        log.info("강제 업데이트 {}: 빌드 {}부터 쓸 수 있다", platform, min);
        return new MinimumBuild(min, url);
    }

    private static @Nullable Integer number(@Nullable String value) {
        try {
            return value == null ? null : Integer.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
