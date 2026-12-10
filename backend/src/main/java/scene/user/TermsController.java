package scene.user;

import java.util.Arrays;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 가입 화면의 약관 목록. 로그인 전에 부른다 */
@RestController
@EnableConfigurationProperties(TermsProperties.class)
class TermsController {

    private final String baseUrl;

    TermsController(TermsProperties properties) {
        this.baseUrl = properties.baseUrl() == null ? "" : properties.baseUrl().replaceAll("/+$", "");
    }

    @GetMapping("/terms")
    List<TermsItem> terms() {
        return Arrays.stream(Terms.values())
                .map(t -> new TermsItem(t.name(), t.version(), t.title(), baseUrl + t.path(), t.required()))
                .toList();
    }

    record TermsItem(String type, String version, String title, String url, boolean required) {
    }
}
