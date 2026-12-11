package scene.common.batch;

import javax.sql.DataSource;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 일괄 처리. 작업 메서드에 {@code @Scheduled} + {@code @SchedulerLock}을 단다.
 * 잠금은 shedlock 표에 DB 시계로 잡아 서버가 여러 대(배포 중 겹침)여도 한 번만 돈다.
 * 작업의 판정(예: 30일 지남)은 {@code Clock}을 쓴다.
 */
@Configuration(proxyBeanMethods = false)
@EnableSchedulerLock(defaultLockAtMostFor = "PT30M")
public class BatchConfig {

    @Bean
    LockProvider lockProvider(DataSource dataSource) {
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(new JdbcTemplate(dataSource))
                .usingDbTime()
                .build());
    }

    /** 일정. {@code scene.batch.enabled=false}면 끈다 (테스트는 작업 메서드를 직접 부른다) */
    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnProperty(name = "scene.batch.enabled", havingValue = "true", matchIfMissing = true)
    static class Scheduling {
    }
}
