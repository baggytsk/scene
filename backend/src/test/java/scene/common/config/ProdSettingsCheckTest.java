package scene.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ProdSettingsCheckTest {

    private static final List<String> ALL = List.of(
            "spring.datasource.url=jdbc:postgresql://db/scene",
            "spring.datasource.username=scene_app",
            "spring.datasource.password=pw",
            "scene.auth.token-secret=secret",
            "scene.auth.web-url=https://thescene.co.kr",
            "scene.kakao.client-id=id",
            "scene.kakao.client-secret=secret",
            "scene.kakao.redirect-uri=https://api.thescene.co.kr/auth/kakao/callback",
            "scene.kakao.admin-key=admin",
            "scene.apple.key-id=K1",
            "scene.apple.private-key=key",
            "scene.photos.bucket=bucket",
            "scene.photos.cdn-url=https://cdn.example",
            "scene.photos.sign-key-id=K1",
            "scene.photos.sign-private-key=key",
            "scene.share.base-url=https://link.thescene.co.kr",
            "scene.share.android-cert-sha256=AA:BB",
            "scene.terms.base-url=https://thescene.co.kr",
            "scene.web.allowed-origins[0]=https://thescene.co.kr",
            "scene.push.expo-enabled=true");

    private final ApplicationContextRunner prod = new ApplicationContextRunner()
            .withUserConfiguration(ProdSettingsCheck.class)
            .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod"));

    @Test
    void 모두_있으면_시작한다() {
        prod.withPropertyValues(ALL.toArray(String[]::new)).run(ctx -> assertThat(ctx).hasNotFailed());
    }

    @Test
    void 하나라도_비면_이름을_대며_시작하지_않는다() {
        for (String line : ALL) {
            List<String> without = new ArrayList<>(ALL);
            without.remove(line);
            String name = line.substring(0, line.indexOf('='));
            prod.withPropertyValues(without.toArray(String[]::new)).run(ctx -> {
                assertThat(ctx).hasFailed();
                assertThat(ctx.getStartupFailure()).hasMessageContaining(name);
            });
        }
    }

    @Test
    void 푸시가_꺼져_있으면_시작하지_않는다() {
        List<String> off = new ArrayList<>(ALL);
        off.set(off.size() - 1, "scene.push.expo-enabled=false");
        prod.withPropertyValues(off.toArray(String[]::new)).run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void prod가_아니면_검사하지_않는다() {
        new ApplicationContextRunner().withUserConfiguration(ProdSettingsCheck.class)
                .run(ctx -> assertThat(ctx).hasNotFailed());
    }
}
