package scene.common.web;

import java.net.URI;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 공유 링크 설정 (`scene.share.*`, docs: 공유 페이지 · 앱 링크).
 *
 * @param baseUrl           공유 링크 앞부분 (운영 {@code https://link.thescene.co.kr}). 비면 응답의 shareUrl이 빈다
 * @param separateHost      공유 호스트에서는 공유 경로만 받는다 (운영). local처럼 API와 같은 주소면 끈다
 * @param appScheme         앱 주소 이름 ('앱에서 열기')
 * @param androidPackage    Android 패키지 (intent 주소 · assetlinks)
 * @param iosAppIds         팀 ID + 번들 ID (apple-app-site-association)
 * @param androidCertSha256 Android 서명 지문 SHA-256 (업로드 키 + Play 앱 서명 키)
 * @param appStoreUrl       비면 설치 안내에서 뺀다
 * @param playStoreUrl      비면 설치 안내에서 빼고, Android '앱에서 열기'의 대체 주소는 웹 주소
 */
@ConfigurationProperties("scene.share")
public record ShareProperties(@Nullable String baseUrl, @DefaultValue("true") boolean separateHost,
        @DefaultValue("scene") String appScheme, @DefaultValue("kr.co.thescene.app") String androidPackage,
        @Nullable List<String> iosAppIds, @Nullable List<String> androidCertSha256, @Nullable String appStoreUrl,
        @Nullable String playStoreUrl) {

    public ShareProperties {
        baseUrl = blankToNull(baseUrl);
        if (baseUrl != null) {
            baseUrl = baseUrl.replaceAll("/+$", "");
            if (URI.create(baseUrl).getHost() == null) {
                throw new IllegalArgumentException("scene.share.base-url은 https://호스트 모양이어야 한다: " + baseUrl);
            }
        }
        iosAppIds = clean(iosAppIds);
        androidCertSha256 = clean(androidCertSha256);
        appStoreUrl = blankToNull(appStoreUrl);
        playStoreUrl = blankToNull(playStoreUrl);
    }

    /** 공유 링크의 호스트 (설정이 없으면 null) */
    public @Nullable String host() {
        return baseUrl == null ? null : URI.create(baseUrl).getHost();
    }

    private static @Nullable String blankToNull(@Nullable String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static List<String> clean(@Nullable List<String> values) {
        return values == null ? List.of() : values.stream().map(String::trim).filter(v -> !v.isEmpty()).toList();
    }
}
