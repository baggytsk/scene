package scene.common.time;

import java.time.Clock;
import java.time.ZoneId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;

/**
 * 시각은 주입받은 {@link Clock}으로 읽는다 ({@code Instant.now()} 대신 {@code clock.instant()}).
 * 테스트가 시각을 고정 · 이동할 수 있다. 엔티티 팩토리는 시각을 인자로 받는다.
 */
@Configuration(proxyBeanMethods = false)
public class TimeConfig {

    private static final Logger log = LoggerFactory.getLogger(TimeConfig.class);

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** 배포 때 JVM 시간대가 UTC인지 로그로 확인한다 (@SpringBootTest는 main()을 부르지 않아 테스트로 못 잡는다) */
    @EventListener(ApplicationReadyEvent.class)
    void logTimeZone() {
        log.info("JVM 시간대: {}", ZoneId.systemDefault());
    }
}
