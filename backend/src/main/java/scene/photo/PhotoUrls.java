package scene.photo;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.cloudfront.CloudFrontUtilities;
import software.amazon.awssdk.services.cloudfront.model.CannedSignerRequest;

/** 붙인 사진의 주소. 글 · 프로필 응답이 싣는다. 공개 사진은 고정 주소, 동아리 내부 사진은 곧 만료되는 서명 주소 */
@Component
@EnableConfigurationProperties(PhotoProperties.class)
public class PhotoUrls {

    /** 만료를 구간 끝에 맞춘다: 같은 구간의 응답은 주소가 같아 앱의 이미지 캐시가 듣는다 */
    static final Duration WINDOW = Duration.ofMinutes(10);
    /** 구간이 이보다 적게 남았으면 다음 구간 끝까지 준다 (받자마자 만료되지 않게). 그래서 최대 12분 */
    static final Duration MIN_LEFT = Duration.ofMinutes(2);

    /** 메모리 상한 (주소 하나 약 0.5KB). 넘으면 비우고 다시 모은다 */
    private static final int MAX_CACHED = 10_000;

    /** 한 구간에 서명한 주소들. RSA 서명이 느려서(부원 목록이면 수십 번) 같은 구간에서는 다시 서명하지 않는다 */
    private record Signed(Instant expiry, Map<String, String> urls) {
    }

    private final String base;
    private final Clock clock;
    private final CloudFrontUtilities cloudFront = CloudFrontUtilities.create();
    private final @Nullable String signKeyId;
    private final @Nullable PrivateKey signKey;
    private volatile Signed signed = new Signed(Instant.EPOCH, new ConcurrentHashMap<>());

    PhotoUrls(PhotoProperties properties, Clock clock) {
        this.base = properties.cdnUrl() == null ? "" : properties.cdnUrl().replaceAll("/+$", "");
        this.clock = clock;
        this.signKeyId = blankToNull(properties.signKeyId());
        String key = blankToNull(properties.signPrivateKey());
        if ((signKeyId == null) != (key == null)) {
            throw new IllegalStateException("scene.photos.sign-key-id와 sign-private-key는 함께 있어야 한다");
        }
        this.signKey = key == null ? null : parse(key);
    }

    public String published(UUID photoPublicId, PhotoKeys.Variant variant) {
        return base + "/" + PhotoKeys.published(photoPublicId, variant);
    }

    /** 부르는 쪽이 부원인지 확인한 응답에만 싣는다. 서명 키가 없는 환경(local · 테스트)은 서명 없는 주소 */
    public String internal(UUID photoPublicId, PhotoKeys.Variant variant) {
        String url = base + "/" + PhotoKeys.internal(photoPublicId, variant);
        if (signKey == null) {
            return url;
        }
        Instant expiry = expiry(clock.instant());
        Signed now = signed;
        if (!now.expiry().equals(expiry) || now.urls().size() >= MAX_CACHED) {
            now = new Signed(expiry, new ConcurrentHashMap<>());
            signed = now;
        }
        return now.urls().computeIfAbsent(url, u -> sign(u, expiry));
    }

    private String sign(String url, Instant expiry) {
        return cloudFront.getSignedUrlWithCannedPolicy(CannedSignerRequest.builder()
                .resourceUrl(url)
                .keyPairId(signKeyId)
                .privateKey(signKey)
                .expirationDate(expiry)
                .build()).url();
    }

    static Instant expiry(Instant now) {
        long window = WINDOW.toSeconds();
        Instant end = Instant.ofEpochSecond((now.getEpochSecond() / window + 1) * window);
        return Duration.between(now, end).compareTo(MIN_LEFT) < 0 ? end.plus(WINDOW) : end;
    }

    private static PrivateKey parse(String base64) {
        try {
            return KeyFactory.getInstance("RSA")
                    .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            // 원인 예외는 붙이지 않는다: 메시지에 키 조각이 실릴 수 있다
            throw new IllegalStateException("scene.photos.sign-private-key가 PKCS#8 RSA 키(Base64)가 아니다");
        }
    }

    private static @Nullable String blankToNull(@Nullable String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
