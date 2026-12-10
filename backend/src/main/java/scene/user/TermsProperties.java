package scene.user;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 약관 설정 (`scene.terms.*`).
 *
 * @param baseUrl 약관 글이 있는 웹 주소 앞부분. 비우면 경로만 내려준다 (웹과 같은 도메인)
 */
@ConfigurationProperties("scene.terms")
public record TermsProperties(@Nullable String baseUrl) {
}
