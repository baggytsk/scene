package scene.app;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** 강제 업데이트 설정 (`scene.app-version.*`). 비면 막지 않는다 */
@ConfigurationProperties("scene.app-version")
public record AppVersionProperties(@Nullable Platform ios, @Nullable Platform android) {

    /**
     * 번호는 글자로 받는다: 숫자가 아닌 값 때문에 서버가 못 뜨지 않게 {@link AppVersionController}가 읽는다.
     *
     * @param minBuild    이 번호보다 낮은 빌드를 막는다
     * @param latestBuild 스토어에서 받을 수 있는 가장 최근 빌드. 최소가 이보다 크면 잘못 넣은 값으로 본다
     * @param updateUrl   업데이트할 곳 (https)
     */
    public record Platform(@Nullable String minBuild, @Nullable String latestBuild, @Nullable String updateUrl) {
    }
}
