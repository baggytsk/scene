package scene.photo;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * local 프로필에서 공개 사진을 {@code /local-photos/public/**}로 내보낸다 (운영의 CloudFront 대신).
 * 동아리 내부 사진 {@code internal/}도 서명을 보지 않고 내보낸다 — 이 프로필에서만.
 * {@code temp/}는 내보내지 않는다. 다른 프로필에는 이 경로가 없어 404.
 */
@Configuration(proxyBeanMethods = false)
@Profile("local")
class LocalPhotoConfig implements WebMvcConfigurer {

    private final LocalPhotoStorage storage;

    LocalPhotoConfig(LocalPhotoStorage storage) {
        this.storage = storage;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/local-photos/public/**")
                .addResourceLocations(storage.root().resolve("public").toUri().toString());
        registry.addResourceHandler("/local-photos/internal/**")
                .addResourceLocations(storage.root().resolve("internal").toUri().toString());
    }
}
