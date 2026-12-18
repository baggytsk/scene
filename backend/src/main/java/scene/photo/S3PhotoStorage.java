package scene.photo;

import org.jspecify.annotations.Nullable;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.MetadataDirective;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

/**
 * S3 사진 저장소 (prod). 버킷은 비공개이고 CloudFront가 {@code public/}만 내보낸다.
 *
 * <p>{@code public/} 키는 덮어쓰지 않으므로(새 사진 = 새 공개 ID) 1년 immutable 캐시를 단다.
 * 복사할 때 메타데이터를 다시 써서, {@code temp/}에서 온 파일도 공개 키의 캐시 규칙을 받는다.
 */
class S3PhotoStorage implements PhotoStorage {

    static final String CONTENT_TYPE = "image/jpeg";
    static final String PUBLIC_CACHE = "public, max-age=31536000, immutable";
    static final String PRIVATE_CACHE = "private, no-store";
    private static final String PUBLIC_PREFIX = "public/";

    private final S3Client s3;
    private final String bucket;

    S3PhotoStorage(S3Client s3, @Nullable String bucket) {
        if (bucket == null || bucket.isBlank()) {
            throw new IllegalStateException("scene.photos.bucket이 없다");
        }
        this.s3 = s3;
        this.bucket = bucket;
    }

    @Override
    public void put(String key, byte[] jpeg) {
        s3.putObject(PutObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .contentType(CONTENT_TYPE)
                .cacheControl(cacheControl(key))
                .build(), RequestBody.fromBytes(jpeg));
    }

    @Override
    public void copy(String fromKey, String toKey) {
        s3.copyObject(CopyObjectRequest.builder()
                .sourceBucket(bucket)
                .sourceKey(fromKey)
                .destinationBucket(bucket)
                .destinationKey(toKey)
                .metadataDirective(MetadataDirective.REPLACE)
                .contentType(CONTENT_TYPE)
                .cacheControl(cacheControl(toKey))
                .build());
    }

    /** S3 DeleteObject는 없는 키에도 성공한다 */
    @Override
    public void delete(String key) {
        s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
    }

    private static String cacheControl(String key) {
        return key.startsWith(PUBLIC_PREFIX) ? PUBLIC_CACHE : PRIVATE_CACHE;
    }
}
