package scene.photo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.web.util.UriComponentsBuilder;
import scene.support.MutableClock;

/** 내부 사진 서명 주소: 만료 구간 · 진짜 키로 검증되는 서명 · 잘못된 설정. CloudFront 자체는 배포 뒤 확인한다 */
class PhotoUrlsTest {

    private static final UUID PHOTO = UUID.fromString("0193c2a0-0000-7000-8000-000000000001");
    private static KeyPair keys;
    private static String privateKey;

    @BeforeAll
    static void makeKeys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keys = generator.generateKeyPair();
        privateKey = Base64.getEncoder().encodeToString(keys.getPrivate().getEncoded());
    }

    @Test
    void 서명은_공개_키로_검증되고_주소와_만료_시각에_묶인다() throws Exception {
        String url = urls("K123", privateKey, "2026-12-23T07:03:00Z").internal(PHOTO, PhotoKeys.Variant.DISPLAY);

        var query = UriComponentsBuilder.fromUriString(url).build().getQueryParams();
        long expires = Instant.parse("2026-12-23T07:10:00Z").getEpochSecond();
        assertThat(url).startsWith("https://cdn.example/internal/photos/" + PHOTO + "/display.jpg?");
        assertThat(query.getFirst("Key-Pair-Id")).isEqualTo("K123");
        assertThat(query.getFirst("Expires")).isEqualTo(String.valueOf(expires));
        // AWS 문서의 canned policy 모양
        String policy = "{\"Statement\":[{\"Resource\":\"https://cdn.example/internal/photos/" + PHOTO
                + "/display.jpg\",\"Condition\":{\"DateLessThan\":{\"AWS:EpochTime\":" + expires + "}}}]}";
        Signature verifier = Signature.getInstance("SHA1withRSA");
        verifier.initVerify(keys.getPublic());
        verifier.update(policy.getBytes(StandardCharsets.UTF_8));
        String signature = query.getFirst("Signature").replace('-', '+').replace('_', '=').replace('~', '/');
        assertThat(verifier.verify(Base64.getDecoder().decode(signature))).isTrue();
    }

    @Test
    void 같은_구간은_같은_주소이고_2분_미만이_남으면_다음_구간까지_준다() {
        assertThat(PhotoUrls.expiry(Instant.parse("2026-12-23T07:00:00Z"))).isEqualTo("2026-12-23T07:10:00Z");
        assertThat(PhotoUrls.expiry(Instant.parse("2026-12-23T07:08:00Z"))).isEqualTo("2026-12-23T07:10:00Z");
        assertThat(PhotoUrls.expiry(Instant.parse("2026-12-23T07:08:01Z"))).isEqualTo("2026-12-23T07:20:00Z");
        assertThat(PhotoUrls.expiry(Instant.parse("2026-12-23T07:09:59Z"))).isEqualTo("2026-12-23T07:20:00Z");

        assertThat(urls("K123", privateKey, "2026-12-23T07:00:01Z").internal(PHOTO, PhotoKeys.Variant.THUMB))
                .isEqualTo(urls("K123", privateKey, "2026-12-23T07:07:59Z").internal(PHOTO, PhotoKeys.Variant.THUMB));
    }

    @Test
    void 구간이_바뀌면_모아_둔_주소를_쓰지_않는다() {
        MutableClock clock = new MutableClock();
        PhotoUrls urls = new PhotoUrls(new PhotoProperties("https://cdn.example", null, null, null, "K123", privateKey),
                clock);
        String first = urls.internal(PHOTO, PhotoKeys.Variant.THUMB);

        assertThat(urls.internal(PHOTO, PhotoKeys.Variant.THUMB)).isSameAs(first);
        assertThat(urls.internal(PHOTO, PhotoKeys.Variant.DISPLAY)).isNotEqualTo(first);
        clock.advance(PhotoUrls.WINDOW);
        assertThat(urls.internal(PHOTO, PhotoKeys.Variant.THUMB)).isNotEqualTo(first);
    }

    @Test
    void 공개_사진은_서명하지_않고_키가_없으면_내부도_서명하지_않는다() {
        assertThat(urls("K123", privateKey, "2026-12-23T07:00:00Z").published(PHOTO, PhotoKeys.Variant.THUMB))
                .isEqualTo("https://cdn.example/public/photos/" + PHOTO + "/thumb.jpg");
        assertThat(urls("", "", "2026-12-23T07:00:00Z").internal(PHOTO, PhotoKeys.Variant.THUMB))
                .isEqualTo("https://cdn.example/internal/photos/" + PHOTO + "/thumb.jpg");
    }

    @Test
    void 키가_반만_있거나_깨졌으면_시작하지_않고_키를_메시지에_싣지_않는다() {
        assertThatThrownBy(() -> urls("K123", null, "2026-12-23T07:00:00Z")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> urls(null, privateKey, "2026-12-23T07:00:00Z"))
                .isInstanceOf(IllegalStateException.class).hasMessageNotContaining(privateKey);
        assertThatThrownBy(() -> urls("K123", "abcd", "2026-12-23T07:00:00Z"))
                .isInstanceOf(IllegalStateException.class).hasMessageNotContaining("abcd").hasNoCause();
    }

    private static PhotoUrls urls(String keyId, String key, String now) {
        return new PhotoUrls(new PhotoProperties("https://cdn.example/", null, null, null, keyId, key),
                Clock.fixed(Instant.parse(now), ZoneOffset.UTC));
    }
}
