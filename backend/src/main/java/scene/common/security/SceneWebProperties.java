package scene.common.security;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 웹 출처 설정 (`scene.web.*`).
 *
 * @param allowedOrigins CORS 허용 출처이자 CSRF(Origin 검사) 허용 목록. 같은 값을 쓴다.
 *                       와일드카드는 받지 않는다 (자격 증명을 허용하므로). 개발 주소는 local 프로필에만.
 */
@ConfigurationProperties("scene.web")
public record SceneWebProperties(@Nullable List<String> allowedOrigins) {

    public SceneWebProperties {
        allowedOrigins = allowedOrigins == null ? List.of() : List.copyOf(allowedOrigins);
        for (String origin : allowedOrigins) {
            if (origin.contains("*")) {
                throw new IllegalArgumentException("scene.web.allowed-origins에 와일드카드를 쓸 수 없다: " + origin);
            }
        }
    }
}
