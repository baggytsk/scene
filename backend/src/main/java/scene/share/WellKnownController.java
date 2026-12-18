package scene.share;

import io.swagger.v3.oas.annotations.Hidden;
import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import scene.common.web.ShareProperties;

/**
 * 앱 링크 확인 파일. iOS · Android가 이 파일로 '이 도메인의 /e · /c 링크는 이 앱이 연다'를 확인한다.
 * 둘 다 리다이렉트 없이 200 · application/json이어야 한다 (Apple · Android 문서).
 */
@Hidden
@RestController
class WellKnownController {

    private static final CacheControl CACHE = CacheControl.maxAge(java.time.Duration.ofHours(1)).cachePublic();

    private final ShareProperties share;

    WellKnownController(ShareProperties share) {
        this.share = share;
    }

    @GetMapping(value = "/.well-known/apple-app-site-association", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Map<String, Object>> appleAppSiteAssociation() {
        Map<String, Object> details = Map.of("appIDs", share.iosAppIds(),
                "components", List.of(Map.of("/", "/e/*"), Map.of("/", "/c/*")));
        return ResponseEntity.ok().cacheControl(CACHE)
                .body(Map.of("applinks", Map.of("details", List.of(details))));
    }

    /** 지문이 없으면 빈 배열 (Android 확인이 실패할 뿐, 링크는 브라우저로 열린다) */
    @GetMapping(value = "/.well-known/assetlinks.json", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<List<Map<String, Object>>> assetLinks() {
        if (share.androidCertSha256().isEmpty()) {
            return ResponseEntity.ok().cacheControl(CACHE).body(List.of());
        }
        return ResponseEntity.ok().cacheControl(CACHE).body(List.of(Map.of(
                "relation", List.of("delegate_permission/common.handle_all_urls"),
                "target", Map.of("namespace", "android_app", "package_name", share.androidPackage(),
                        "sha256_cert_fingerprints", share.androidCertSha256()))));
    }
}
