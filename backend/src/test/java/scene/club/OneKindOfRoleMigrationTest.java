package scene.club;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import scene.TestcontainersConfiguration;

/** V44: 매니저 역할을 같은 이름과 권한의 보통 역할로 옮긴다. 매니저가 있는 DB를 V43에서 올려 본다 */
class OneKindOfRoleMigrationTest {

    @Test
    void 매니저가_보통_역할이_되고_이름이_겹치면_번호가_붙고_권한과_소속은_그대로다() {
        try (PostgreSQLContainer postgres = new PostgreSQLContainer(TestcontainersConfiguration.POSTGRES_IMAGE)) {
            postgres.start();
            DriverManagerDataSource source = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
                    postgres.getPassword());
            JdbcTemplate jdbc = new JdbcTemplate(source);
            migrate(source, "43");
            jdbc.execute("ALTER TABLE clubs DROP CONSTRAINT clubs_owner_membership_fkey");
            long first = club(jdbc, "첫동아리");
            long second = club(jdbc, "둘째동아리");
            jdbc.update("INSERT INTO club_roles (club_id, name) VALUES (?, 'Crew'), (?, '담당 2')", first, first);
            String longName = "가".repeat(20);
            manager(jdbc, first, "crew", true);
            manager(jdbc, first, "담당", true);
            manager(jdbc, first, "담당", true);
            manager(jdbc, first, longName, true);
            manager(jdbc, first, longName, true);
            manager(jdbc, first, "안 쓰는 담당", false);
            manager(jdbc, second, "담당", true);

            migrate(source, "44");

            assertThat(jdbc.queryForList("""
                    SELECT r.name || ':' || p.permission || ':' || count(m.id) FROM club_roles r
                    JOIN club_role_permissions p ON p.role_id = r.id
                    LEFT JOIN club_memberships m ON m.role_id = r.id
                    WHERE r.club_id = ? GROUP BY r.id, p.permission ORDER BY r.id""", String.class, first))
                    .isEqualTo(List.of("crew 2:ITEM_MANAGE:1", "담당:ITEM_MANAGE:1", "담당 3:ITEM_MANAGE:1",
                            longName + ":ITEM_MANAGE:1", "가".repeat(18) + " 2:ITEM_MANAGE:1"));
            assertThat(jdbc.queryForList("SELECT name FROM club_roles WHERE club_id = ?", String.class, second))
                    .containsExactly("담당");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM club_roles WHERE member_user_id IS NOT NULL", Long.class))
                    .isZero();
        }
    }

    private static void migrate(DriverManagerDataSource source, String version) {
        Flyway.configure().dataSource(source).target(version).load().migrate();
    }

    private static long user(JdbcTemplate jdbc) {
        return jdbc.queryForObject("INSERT INTO users (status, nickname) SELECT 'ACTIVE', '이전' || count(*) FROM users "
                + "RETURNING id", Long.class);
    }

    private static long club(JdbcTemplate jdbc, String name) {
        return jdbc.queryForObject("""
                INSERT INTO clubs (type, name, region, owner_user_id, owner_status)
                VALUES ('CREW', ?, 'SEOUL', ?, 'ACTIVE') RETURNING id""", Long.class, name, user(jdbc));
    }

    private static void manager(JdbcTemplate jdbc, long club, String name, boolean used) {
        long user = user(jdbc);
        long member = jdbc.queryForObject("INSERT INTO club_memberships (club_id, user_id, status, applied_at) "
                + "VALUES (?, ?, 'PENDING', now()) RETURNING id", Long.class, club, user);
        long role = jdbc.queryForObject("INSERT INTO club_roles (club_id, name, member_user_id) VALUES (?, ?, ?) RETURNING id",
                Long.class, club, name, user);
        jdbc.update("INSERT INTO club_role_permissions (role_id, permission) VALUES (?, 'ITEM_MANAGE')", role);
        if (used) {
            jdbc.update("UPDATE club_memberships SET status = 'ACTIVE', role_id = ?, joined_at = now(), applied_at = NULL "
                    + "WHERE id = ?", role, member);
        }
    }
}
