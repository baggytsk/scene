package scene.photo;

import java.util.UUID;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/** 붙인 공개 사진의 고정 주소. 글 · 프로필 응답이 싣는다 */
@Component
@EnableConfigurationProperties(PhotoProperties.class)
public class PhotoUrls {

    private final PhotoProperties properties;

    PhotoUrls(PhotoProperties properties) {
        this.properties = properties;
    }

    public String published(UUID photoPublicId, PhotoKeys.Variant variant) {
        String base = properties.cdnUrl() == null ? "" : properties.cdnUrl().replaceAll("/+$", "");
        return base + "/" + PhotoKeys.published(photoPublicId, variant);
    }
}
