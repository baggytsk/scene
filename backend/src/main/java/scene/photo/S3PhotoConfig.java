package scene.photo;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * 운영(prod 프로필) 사진 저장소. 자격 증명은 SDK 기본 체인 — 서버에서는 EC2 인스턴스 역할이라 키를 두지 않는다.
 * 컨테이너 안에서 인스턴스 역할을 읽으려면 EC2 메타데이터 홉 제한이 2 이상이어야 한다.
 */
@Configuration(proxyBeanMethods = false)
@Profile("prod")
class S3PhotoConfig {

    /** 종료할 때 연결 풀을 닫는다 (S3Client.close를 Spring이 부름) */
    @Bean
    S3Client photoS3Client(PhotoProperties properties) {
        String region = properties.region();
        if (region == null || region.isBlank()) {
            throw new IllegalStateException("scene.photos.region이 없다");
        }
        return S3Client.builder().region(Region.of(region)).build();
    }

    @Bean
    S3PhotoStorage s3PhotoStorage(S3Client photoS3Client, PhotoProperties properties) {
        return new S3PhotoStorage(photoS3Client, properties.bucket());
    }
}
