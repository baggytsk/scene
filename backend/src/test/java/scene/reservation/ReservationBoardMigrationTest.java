package scene.reservation;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import scene.TestcontainersConfiguration;

/** V39 자료에서 V40으로 올린다: 지금 부원은 다 본 것으로 시작하고, 공간은 제한 없음, 앞 서버의 넣기 문장도 된다 */
class ReservationBoardMigrationTest {

    @Test
    void 지금_부원은_다_본_것으로_시작하고_앞_서버의_문장도_된다() {
        try (PostgreSQLContainer postgres = new PostgreSQLContainer(TestcontainersConfiguration.POSTGRES_IMAGE)) {
            postgres.start();
            var source = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            JdbcTemplate jdbc = new JdbcTemplate(source);
            migrate(source, "39");
            jdbc.execute("ALTER TABLE clubs DROP CONSTRAINT clubs_owner_membership_fkey");
            long user = jdbc.queryForObject("INSERT INTO users (status, nickname) VALUES ('ACTIVE', '부원') RETURNING id", Long.class);
            long club = club(jdbc, "글있음", user);
            long empty = club(jdbc, "글없음", user);
            long resource = resource(jdbc, club, "연습실");
            jdbc.update("INSERT INTO posts (club_id, kind, author_user_id, title, body, deleted_at, deleted_by_user_id) VALUES (?, 'POST', ?, 'a', 'a', NULL, NULL), "
                    + "(?, 'POST', ?, 'b', 'b', now(), ?)", club, user, club, user, user);

            migrate(source, "40");

            assertThat(seen(jdbc, club)).isEqualTo(jdbc.queryForObject("SELECT max(id) FROM posts", Long.class));
            assertThat(seen(jdbc, empty)).isNull();
            assertThat(jdbc.queryForObject("SELECT open_hour || '~' || close_hour FROM resources WHERE id = ?", String.class,
                    resource)).isEqualTo("0~24");
            // 되돌린 앞 서버가 쓰는 문장 (새 칸을 모름)
            resource(jdbc, club, "되돌린 뒤");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM resources", Long.class)).isEqualTo(2);
        }
    }

    private static void migrate(DriverManagerDataSource source, String version) {
        Flyway.configure().dataSource(source).target(version).load().migrate();
    }

    private static long club(JdbcTemplate jdbc, String name, long owner) {
        long club = jdbc.queryForObject("INSERT INTO clubs (type, name, region, owner_user_id, owner_status) "
                + "VALUES ('CREW', ?, 'SEOUL', ?, 'ACTIVE') RETURNING id", Long.class, name, owner);
        long role = jdbc.queryForObject("INSERT INTO club_roles (club_id, name) VALUES (?, '멤버') RETURNING id", Long.class, club);
        jdbc.update("INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at) VALUES (?, ?, 'ACTIVE', ?, now())",
                club, owner, role);
        return club;
    }

    private static long resource(JdbcTemplate jdbc, long club, String name) {
        return jdbc.queryForObject("INSERT INTO resources (club_id, kind, name, approval_mode, booking_window_days) "
                + "VALUES (?, 'SPACE', ?, 'AUTO', 14) RETURNING id", Long.class, club, name);
    }

    private static Long seen(JdbcTemplate jdbc, long club) {
        return jdbc.queryForObject("SELECT board_seen_post_id FROM club_memberships WHERE club_id = ?", Long.class, club);
    }
}
