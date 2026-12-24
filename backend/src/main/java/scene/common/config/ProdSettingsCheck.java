package scene.common.config;

import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * 운영(prod)에서 빠지면 서버는 뜨지만 기능이 조용히 꺼지는 설정을 시작할 때 막는다.
 * (local에서는 카카오 · 공유 주소 · 푸시가 비어도 되게 두었기 때문)
 *
 * <p>빈을 만들기 전에 검사해서, DB 접속 · 마이그레이션보다 먼저 빠진 이름을 모두 알려 준다.
 */
@Component
@Profile("prod")
class ProdSettingsCheck implements BeanFactoryPostProcessor, EnvironmentAware {

    /** 설정 이름 → 빠졌을 때 알려 줄 곳 */
    private static final List<String[]> REQUIRED = List.of(
            new String[] {"spring.datasource.url", "SPRING_DATASOURCE_URL"},
            new String[] {"spring.datasource.username", "SPRING_DATASOURCE_USERNAME"},
            new String[] {"spring.datasource.password", "SPRING_DATASOURCE_PASSWORD"},
            new String[] {"scene.auth.token-secret", "SCENE_AUTH_TOKEN_SECRET"},
            new String[] {"scene.auth.web-url", "application-prod.yml"},
            new String[] {"scene.kakao.client-id", "SCENE_KAKAO_CLIENT_ID"},
            new String[] {"scene.kakao.client-secret", "SCENE_KAKAO_CLIENT_SECRET"},
            new String[] {"scene.kakao.redirect-uri", "application-prod.yml"},
            new String[] {"scene.kakao.admin-key", "SCENE_KAKAO_ADMIN_KEY"},
            new String[] {"scene.apple.key-id", "SCENE_APPLE_KEY_ID"},
            new String[] {"scene.apple.private-key", "SCENE_APPLE_PRIVATE_KEY"},
            new String[] {"scene.photos.bucket", "SCENE_PHOTOS_BUCKET"},
            new String[] {"scene.photos.cdn-url", "SCENE_PHOTOS_CDN_URL"},
            new String[] {"scene.photos.sign-key-id", "SCENE_PHOTOS_SIGN_KEY_ID"},
            new String[] {"scene.photos.sign-private-key", "SCENE_PHOTOS_SIGN_PRIVATE_KEY"},
            new String[] {"scene.share.base-url", "application-prod.yml"},
            new String[] {"scene.share.android-cert-sha256", "SCENE_SHARE_ANDROID_CERT_SHA256"},
            new String[] {"scene.terms.base-url", "application-prod.yml"},
            new String[] {"scene.web.allowed-origins[0]", "application-prod.yml"});

    private Environment env;

    @Override
    public void setEnvironment(Environment environment) {
        this.env = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        List<String> missing = new ArrayList<>();
        for (String[] item : REQUIRED) {
            String value = env.getProperty(item[0]);
            if (value == null || value.isBlank()) {
                missing.add(item[0] + " (" + item[1] + ")");
            }
        }
        if (!env.getProperty("scene.push.expo-enabled", Boolean.class, false)) {
            missing.add("scene.push.expo-enabled=true (SCENE_PUSH_EXPO_ENABLED)");
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException("운영 설정이 비어 있다: " + String.join(", ", missing));
        }
    }
}
