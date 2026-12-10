package scene.common.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;

/**
 * 제약 → code 표가 실제 스키마와 맞는지, 위반이 어디서 터져도 제약 이름을 꺼내는지.
 */
@SpringBootTest
@AutoConfigureMockMvc // 다른 테스트와 같은 설정이라 컨텍스트 · 컨테이너를 같이 쓴다
@Import(TestcontainersConfiguration.class)
class ConstraintErrorCodesTest {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    /** 이름이 붙는 제약 (NOT NULL은 뺀다: 입력 검증이 막고, PostgreSQL 18부터 이름이 붙어 섞인다) + 유일 인덱스 */
    private List<String> schemaConstraintNames() {
        return jdbc.queryForList("""
                SELECT c.conname
                FROM pg_constraint c
                JOIN pg_class t ON t.oid = c.conrelid
                JOIN pg_namespace n ON n.oid = t.relnamespace
                WHERE n.nspname = 'public'
                  AND t.relname <> 'flyway_schema_history'
                  AND c.contype IN ('p', 'u', 'f', 'c', 'x')
                UNION
                SELECT i.relname
                FROM pg_index x
                JOIN pg_class i ON i.oid = x.indexrelid
                JOIN pg_class t ON t.oid = x.indrelid
                JOIN pg_namespace n ON n.oid = t.relnamespace
                WHERE n.nspname = 'public'
                  AND t.relname <> 'flyway_schema_history'
                  AND x.indisunique
                """, String.class);
    }

    @Test
    void DB의_모든_제약과_유일_인덱스가_표나_목록에_있다() {
        Set<String> listed = new HashSet<>(ConstraintErrorCodes.MAPPED.keySet());
        listed.addAll(ConstraintErrorCodes.NOT_FROM_USER_INPUT);

        assertThat(schemaConstraintNames())
                .as("새 제약은 ConstraintErrorCodes의 MAPPED나 NOT_FROM_USER_INPUT에 넣는다")
                .allSatisfy(name -> assertThat(listed).contains(name));
    }

    @Test
    void 표와_목록의_이름은_모두_실제로_있다() {
        Set<String> schema = new HashSet<>(schemaConstraintNames());

        assertThat(ConstraintErrorCodes.MAPPED.keySet()).allSatisfy(name -> assertThat(schema).contains(name));
        assertThat(ConstraintErrorCodes.NOT_FROM_USER_INPUT).allSatisfy(name -> assertThat(schema).contains(name));
        assertThat(ConstraintErrorCodes.MAPPED.keySet()).doesNotContainAnyElementsOf(
                ConstraintErrorCodes.NOT_FROM_USER_INPUT);
    }

    @Test
    void 커밋_때_터지는_지연_외래_키_위반에서도_제약_이름을_꺼낸다() {
        // 소유자 멤버십 없이 동아리만 만든다. 소유자 외래 키는 지연 검사라 INSERT는 통과하고 커밋 때 터진다
        Throwable thrown = catchThrowable(() -> tx.executeWithoutResult(status -> {
            Long userId = jdbc.queryForObject(
                    "INSERT INTO users (status, nickname) VALUES ('ACTIVE', 'commit') RETURNING id", Long.class);
            jdbc.update("""
                    INSERT INTO clubs (type, name, region, owner_user_id, owner_status)
                    VALUES ('CREW', '커밋 크루', 'SEOUL', ?, 'ACTIVE')""", userId);
        }));

        assertThat(thrown).isNotNull();
        assertThat(ConstraintErrorCodes.find(thrown))
                .get()
                .satisfies(v -> {
                    assertThat(v.constraint()).isEqualTo("clubs_owner_membership_fkey");
                    assertThat(v.sqlState()).isEqualTo("23503");
                    assertThat(v.errorCode()).isEmpty();
                });
    }

    @Test
    void 제약_위반이_아닌_예외는_찾지_않는다() {
        assertThat(ConstraintErrorCodes.find(new IllegalStateException("x", new RuntimeException()))).isEmpty();
    }
}
