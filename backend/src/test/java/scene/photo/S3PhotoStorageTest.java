package scene.photo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.CopyObjectResponse;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.MetadataDirective;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;

/** S3 요청 모양 (키 · 콘텐츠 타입 · 캐시 · 복사 메타데이터). 실제 버킷 확인은 서버 리허설에서 */
class S3PhotoStorageTest {

    private static final UUID PHOTO = UUID.fromString("0193c2a0-0000-7000-8000-000000000001");

    private final RecordingS3 s3 = new RecordingS3();
    private final S3PhotoStorage storage = new S3PhotoStorage(s3, "scene-photos-test");

    @Test
    void temp_키는_비공개_캐시로_올린다() {
        String key = PhotoKeys.temp(PHOTO, PhotoKeys.Variant.DISPLAY);

        storage.put(key, new byte[] {1, 2, 3});

        PutObjectRequest put = s3.puts.getFirst();
        assertThat(put.bucket()).isEqualTo("scene-photos-test");
        assertThat(put.key()).isEqualTo(key);
        assertThat(put.contentType()).isEqualTo("image/jpeg");
        assertThat(put.cacheControl()).isEqualTo("private, no-store");
        assertThat(s3.putBodies.getFirst()).containsExactly(1, 2, 3);
    }

    @Test
    void 공개로_복사하면_메타데이터를_다시_써서_오래_캐시한다() {
        String from = PhotoKeys.temp(PHOTO, PhotoKeys.Variant.THUMB);
        String to = PhotoKeys.published(PHOTO, PhotoKeys.Variant.THUMB);

        storage.copy(from, to);

        CopyObjectRequest copy = s3.copies.getFirst();
        assertThat(copy.sourceBucket()).isEqualTo("scene-photos-test");
        assertThat(copy.sourceKey()).isEqualTo(from);
        assertThat(copy.destinationBucket()).isEqualTo("scene-photos-test");
        assertThat(copy.destinationKey()).isEqualTo(to);
        // COPY면 temp의 private 캐시가 그대로 따라간다
        assertThat(copy.metadataDirective()).isEqualTo(MetadataDirective.REPLACE);
        assertThat(copy.contentType()).isEqualTo("image/jpeg");
        assertThat(copy.cacheControl()).isEqualTo("public, max-age=31536000, immutable");
    }

    @Test
    void 내부로_복사하면_서명_주소만큼만_폰에_캐시한다() {
        storage.copy(PhotoKeys.temp(PHOTO, PhotoKeys.Variant.THUMB), PhotoKeys.internal(PHOTO, PhotoKeys.Variant.THUMB));

        assertThat(s3.copies.getFirst().cacheControl()).isEqualTo("private, max-age=720");
    }

    @Test
    void 지우기는_키만_보낸다() {
        String key = PhotoKeys.published(PHOTO, PhotoKeys.Variant.DISPLAY);

        storage.delete(key);

        DeleteObjectRequest delete = s3.deletes.getFirst();
        assertThat(delete.bucket()).isEqualTo("scene-photos-test");
        assertThat(delete.key()).isEqualTo(key);
    }

    @Test
    void 버킷이_없으면_만들지_않는다() {
        assertThatThrownBy(() -> new S3PhotoStorage(s3, " ")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new S3PhotoStorage(s3, null)).isInstanceOf(IllegalStateException.class);
    }

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesConfig.class, S3PhotoConfig.class);

    @Test
    void prod_프로필에서만_S3_저장소를_만든다() {
        context.withPropertyValues("scene.photos.bucket=scene-photos-test", "scene.photos.region=ap-northeast-2")
                .run(ctx -> assertThat(ctx).doesNotHaveBean(PhotoStorage.class));

        context.withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod"))
                .withPropertyValues("scene.photos.bucket=scene-photos-test", "scene.photos.region=ap-northeast-2")
                .run(ctx -> assertThat(ctx).hasSingleBean(PhotoStorage.class));
    }

    @Test
    void prod에서_버킷이나_리전이_비면_시작하지_않는다() {
        context.withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod"))
                .withPropertyValues("scene.photos.region=ap-northeast-2")
                .run(ctx -> assertThat(ctx).hasFailed());

        context.withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod"))
                .withPropertyValues("scene.photos.bucket=scene-photos-test")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @EnableConfigurationProperties(PhotoProperties.class)
    static class PropertiesConfig {
    }

    /** 요청만 모으는 가짜 클라이언트 (S3Client의 나머지 메서드는 기본 구현이 예외) */
    private static final class RecordingS3 implements S3Client {

        final List<PutObjectRequest> puts = new ArrayList<>();
        final List<byte[]> putBodies = new ArrayList<>();
        final List<CopyObjectRequest> copies = new ArrayList<>();
        final List<DeleteObjectRequest> deletes = new ArrayList<>();

        @Override
        public PutObjectResponse putObject(PutObjectRequest request, RequestBody body) {
            puts.add(request);
            try (InputStream in = body.contentStreamProvider().newStream()) {
                putBodies.add(in.readAllBytes());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return PutObjectResponse.builder().build();
        }

        @Override
        public CopyObjectResponse copyObject(CopyObjectRequest request) {
            copies.add(request);
            return CopyObjectResponse.builder().build();
        }

        @Override
        public DeleteObjectResponse deleteObject(DeleteObjectRequest request) {
            deletes.add(request);
            return DeleteObjectResponse.builder().build();
        }

        @Override
        public String serviceName() {
            return SERVICE_NAME;
        }

        @Override
        public void close() {
        }
    }
}
