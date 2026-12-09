package scene.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * 본 {@code clock} 빈을 테스트 시계로 가린다. 같은 이름이면 Boot가 빈 덮어쓰기를 막아 시작이 실패하므로 다른 이름 + @Primary.
 * 쓰는 테스트는 {@link MutableClock.Reset}도 함께 단다.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestClockConfiguration {

    @Bean
    @Primary
    MutableClock mutableClock() {
        return new MutableClock();
    }
}
