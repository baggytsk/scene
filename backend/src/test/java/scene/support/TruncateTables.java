package scene.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit.jupiter.SpringExtension;

/**
 * API 테스트는 @Transactional을 붙이지 않고 실제로 커밋한다. 테스트 트랜잭션은 롤백돼 커밋이 안 일어나서,
 * 커밋 때 터지는 지연 외래 키 · 버전 충돌이 거짓으로 통과하기 때문이다. 대신 테스트마다 표를 비운다.
 *
 * <p>비우지 않는 표: Flyway 이력 · 기준 데이터(학교 목록). 테스트는 기준 데이터를 바꾸지 않는다.
 * 리포지토리 테스트(@DataJpaTest)는 지금처럼 롤백한다.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@ExtendWith(TruncateTables.Extension.class)
public @interface TruncateTables {

    /** 기준 데이터 표. 마이그레이션으로 기준 데이터를 넣으면 여기에 더한다 */
    Set<String> KEEP = Set.of("flyway_schema_history", "schools");

    class Extension implements AfterEachCallback {

        @Override
        public void afterEach(ExtensionContext context) {
            JdbcTemplate jdbc = SpringExtension.getApplicationContext(context).getBean(JdbcTemplate.class);
            List<String> tables = jdbc.queryForList(
                    "SELECT tablename FROM pg_tables WHERE schemaname = 'public'", String.class).stream()
                    .filter(table -> !KEEP.contains(table))
                    .map(table -> "\"" + table + "\"")
                    .toList();
            if (!tables.isEmpty()) {
                jdbc.execute("TRUNCATE " + String.join(", ", tables) + " RESTART IDENTITY CASCADE");
            }
        }
    }
}
