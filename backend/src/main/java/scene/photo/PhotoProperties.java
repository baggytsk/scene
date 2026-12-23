package scene.photo;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 사진 설정 (`scene.photos.*`).
 *
 * @param cdnUrl 공개 사진 주소 앞부분 (운영은 CloudFront, local은 {@code http://localhost:8080/local-photos}).
 *               실기기 Expo에서 보려면 LAN 주소로 바꾼다
 * @param localDir local 프로필에서 사진을 두는 폴더
 * @param bucket prod 프로필의 S3 버킷 이름
 * @param region prod 프로필의 S3 리전 (예: {@code ap-northeast-2}). 환경에서 찾게 두지 않고 명시한다
 * @param signKeyId 내부 사진 서명 주소의 CloudFront 공개 키 ID. 비우면 서명하지 않는다 (local)
 * @param signPrivateKey 그 짝인 RSA 개인 키 (PKCS#8 DER을 Base64 한 줄로)
 */
@ConfigurationProperties("scene.photos")
public record PhotoProperties(@Nullable String cdnUrl, @Nullable String localDir, @Nullable String bucket,
        @Nullable String region, @Nullable String signKeyId, @Nullable String signPrivateKey) {
}
