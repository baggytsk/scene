package scene.common.web;

import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 공유 링크 주소. 앱은 주소 모양을 모르고 응답의 {@code shareUrl}을 그대로 쓴다 — 한번 나간 링크는 바꿀 수 없어서
 * 모양을 서버 한 곳에 둔다. 경로가 짧은 {@code /e} · {@code /c}인 이유: JSON API {@code /clubs/{id}}와 겹치지 않게
 */
@Component
@EnableConfigurationProperties(ShareProperties.class)
public class ShareLinks {

    public static final String EVENT_PATH = "/e/";
    public static final String CLUB_PATH = "/c/";

    private final ShareProperties properties;

    ShareLinks(ShareProperties properties) {
        this.properties = properties;
    }

    public @Nullable String event(UUID eventId) {
        return link(EVENT_PATH, eventId);
    }

    public @Nullable String club(UUID clubId) {
        return link(CLUB_PATH, clubId);
    }

    private @Nullable String link(String path, UUID id) {
        return properties.baseUrl() == null ? null : properties.baseUrl() + path + id;
    }
}
