package scene.notification.push;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PushProperties.class)
class PushConfig {

    /** 테스트는 @Primary 가짜로 바꾼다 */
    @Bean
    PushSender pushSender(PushProperties properties) {
        return properties.expoEnabled() ? new ExpoPushSender(properties) : new LoggingPushSender();
    }
}
