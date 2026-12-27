package scene.board;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import scene.TestcontainersConfiguration;

/** V42 자료에서 V43으로 올린다: 있던 카테고리는 동아리마다 지금 순서대로 번호를 받고, 앞 서버의 넣기 문장도 된다 */
class PostCategoryOrderMigrationTest {

    @Test
    void 있던_카테고리는_동아리마다_지금_순서를_받는다() {
        try (PostgreSQLContainer postgres = new PostgreSQLContainer(TestcontainersConfiguration.POSTGRES_IMAGE)) {
            postgres.start();
            var source = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            JdbcTemplate jdbc = new JdbcTemplate(source);
            migrate(source, "42");
            jdbc.execute("ALTER TABLE clubs DROP CONSTRAINT clubs_owner_membership_fkey");
            long user = jdbc.queryForObject("INSERT INTO users (status, nickname) VALUES ('ACTIVE', '부원') RETURNING id", Long.class);
            long one = club(jdbc, "하나", user);
            long two = club(jdbc, "둘째", user);
            add(jdbc, one, "연습");
            add(jdbc, two, "모집");
            add(jdbc, one, "후기");

            migrate(source, "43");

            assertThat(orders(jdbc, one)).containsExactly("연습 1", "후기 2");
            assertThat(orders(jdbc, two)).containsExactly("모집 1");
            add(jdbc, one, "되돌린 뒤");
            assertThat(orders(jdbc, one)).containsExactly("연습 1", "후기 2", "되돌린 뒤 0");
        }
    }

    private static void migrate(DriverManagerDataSource source, String version) {
        Flyway.configure().dataSource(source).target(version).load().migrate();
    }

    private static long club(JdbcTemplate jdbc, String name, long owner) {
        return jdbc.queryForObject("INSERT INTO clubs (type, name, region, owner_user_id, owner_status) "
                + "VALUES ('CREW', ?, 'SEOUL', ?, 'ACTIVE') RETURNING id", Long.class, name, owner);
    }

    /** 순서를 모르는 앞 서버의 문장 */
    private static void add(JdbcTemplate jdbc, long club, String name) {
        jdbc.update("INSERT INTO post_categories (club_id, name) VALUES (?, ?)", club, name);
    }

    private static List<String> orders(JdbcTemplate jdbc, long club) {
        return jdbc.queryForList("SELECT name || ' ' || sort_order FROM post_categories WHERE club_id = ? ORDER BY id",
                String.class, club);
    }
}
