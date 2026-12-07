package scene.common.time;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import scene.TestcontainersConfiguration;

/**
 * 시각은 UTC로 다룬다. main()의 시간대 고정은 @SpringBootTest가 main()을 부르지 않아 여기서 못 잡고,
 * 배포 때 시작 로그(JVM 시간대)로 확인한다.
 */
@SpringBootTest
@AutoConfigureMockMvc // 다른 테스트와 같은 설정이라 컨텍스트 · 컨테이너를 같이 쓴다
@Import(TestcontainersConfiguration.class)
class TimeZoneTest {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    Clock clock;

    @Test
    void DB_세션_시간대는_UTC() {
        assertThat(jdbc.queryForObject("SHOW TimeZone", String.class)).isEqualTo("UTC");
    }

    @Test
    void timestamptz에_넣은_시각이_그대로_돌아온다() {
        Instant instant = Instant.parse("2026-12-07T23:59:59.123456Z");

        OffsetDateTime back = jdbc.queryForObject("SELECT ?::timestamptz", OffsetDateTime.class,
                OffsetDateTime.ofInstant(instant, ZoneOffset.UTC));

        assertThat(back.toInstant()).isEqualTo(instant);
        assertThat(back.getOffset()).isEqualTo(ZoneOffset.UTC);
    }

    @Test
    void 주입받는_시계는_UTC() {
        assertThat(clock.getZone()).isEqualTo(ZoneOffset.UTC);
    }
}
