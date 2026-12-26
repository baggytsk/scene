package scene.club;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import scene.TestcontainersConfiguration;

/** V36: 옛 권한을 나누고 운영진을 표시한다. 옛 데이터가 있는 DB를 V35에서 올려 본다 */
class ClubPermissionsMigrationTest {

    /** 배포 전에 운영 DB에서 돌리는 질의 (deploy/README.md) */
    private static final String PREFLIGHT = """
            SELECT c.name || ':' || count(b.id) || ':' || coalesce(min(b.id) = c.default_join_role_id, false)
            FROM clubs c
            LEFT JOIN club_roles b ON b.club_id = c.id
                AND NOT EXISTS (SELECT 1 FROM club_role_history h WHERE h.role_public_id = b.public_id AND h.action = 'CREATED')
            WHERE c.deleted_at IS NULL
            GROUP BY c.id HAVING count(b.id) <> 3 OR min(b.id) = c.default_join_role_id
            ORDER BY c.id""";

    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(TestcontainersConfiguration.POSTGRES_IMAGE);
    private static JdbcTemplate jdbc;
    private static DriverManagerDataSource dataSource;

    @BeforeAll
    static void start() {
        POSTGRES.start();
        dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        jdbc = new JdbcTemplate(dataSource);
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void 짝_권한은_부모가_있던_역할에만_생기고_운영진은_처음_셋이_남은_동아리에만_표시한다() {
        migrate("35");
        long user = jdbc.queryForObject("INSERT INTO users (status, nickname) VALUES ('ACTIVE', '이전') RETURNING id", Long.class);
        // 이름을 바꾸고 · 멤버에 운영 권한을 주고 · 역할을 더 만든 동아리
        long changed = club("바꾼동아리", user);
        long staff = role(changed, "임원진", "POST_WRITE", "RESOURCE_MANAGE", "NOTICE_MANAGE", "MEMBER_MANAGE");
        long member = role(changed, "멤버", "POST_WRITE", "NOTICE_MANAGE");
        role(changed, "뷰어");
        created(changed, role(changed, "공간", "RESOURCE_MANAGE"), user);
        created(changed, role(changed, "승인", "RESERVATION_APPROVE", "CLUB_MANAGE"), user);
        joinRole(changed, member);
        // 운영진 권한을 모두 뺀 동아리
        long emptied = club("뺀동아리", user);
        long emptyStaff = role(emptied, "운영진");
        joinRole(emptied, role(emptied, "멤버", "POST_WRITE"));
        role(emptied, "뷰어");
        // 처음 셋 중 하나를 지운 동아리
        long deleted = club("지운동아리", user);
        role(deleted, "운영진", "CLUB_MANAGE");
        joinRole(deleted, role(deleted, "멤버"));
        created(deleted, role(deleted, "새역할"), user);
        // 운영진이 가입 기본 역할인 동아리
        long joining = club("기본동아리", user);
        joinRole(joining, role(joining, "운영진", "NOTICE_MANAGE"));
        role(joining, "멤버");
        role(joining, "뷰어");

        assertThat(jdbc.queryForList(PREFLIGHT, String.class)).containsExactly("지운동아리:2:false", "기본동아리:3:true");
        List<String> coversBefore = covers();
        List<String> oldRows = permissionRows();

        migrate("36");
        assertThat(migrate("36")).as("두 번 켜도 한 번만").isZero();

        assertThat(roles(changed)).containsExactly(
                "임원진:ITEM_MANAGE,MEMBER_MANAGE,NOTICE_MANAGE,POST_MANAGE,POST_WRITE,RESOURCE_MANAGE",
                "멤버:NOTICE_MANAGE,POST_MANAGE,POST_WRITE", "뷰어:", "공간:ITEM_MANAGE,RESOURCE_MANAGE",
                "승인:CLUB_MANAGE,RESERVATION_APPROVE");
        assertThat(permissionRows()).containsAll(oldRows);
        assertThat(covers()).as("덮는다 관계가 그대로").isEqualTo(coversBefore);
        assertThat(jdbc.queryForList("SELECT id FROM club_roles WHERE staff AND club_id <> ? ORDER BY id", Long.class,
                joining)).containsExactly(staff, emptyStaff);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM club_role_history WHERE action <> 'CREATED'", Long.class)).isZero();

        // 매니저 역할에는 운영진 표시를 붙일 수 없고, 매니저끼리만 이름이 같아도 된다
        jdbc.update("INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at) VALUES (?, ?, 'ACTIVE', ?, now()) "
                + "ON CONFLICT DO NOTHING", changed, user, member);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO club_roles (club_id, name, staff, member_user_id) VALUES (?, 'x', true, ?)", deleted, user))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("club_roles_staff_shared_check");
        jdbc.update("INSERT INTO club_roles (club_id, name, member_user_id) VALUES (?, '멤버', ?)", changed, user);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO club_roles (club_id, name) VALUES (?, '멤버')", changed))
                .hasMessageContaining("club_roles_club_name_key");
    }

    private static int migrate(String version) {
        return Flyway.configure().dataSource(dataSource).target(version).load().migrate().migrationsExecuted;
    }

    /** 외래 키가 서로 가리켜서 동아리 · 역할 · 소속을 한 문장씩 넣을 수 없다. 소유자 검사만 잠시 뺀다 */
    private static long club(String name, long owner) {
        jdbc.execute("ALTER TABLE clubs DROP CONSTRAINT IF EXISTS clubs_owner_membership_fkey");
        return jdbc.queryForObject("""
                INSERT INTO clubs (type, name, region, owner_user_id, owner_status)
                VALUES ('CREW', ?, 'SEOUL', ?, 'ACTIVE') RETURNING id""", Long.class, name, owner);
    }

    private static long role(long club, String name, String... permissions) {
        long role = jdbc.queryForObject("INSERT INTO club_roles (club_id, name) VALUES (?, ?) RETURNING id", Long.class, club,
                name);
        for (String permission : permissions) {
            jdbc.update("INSERT INTO club_role_permissions (role_id, permission) VALUES (?, ?)", role, permission);
        }
        return role;
    }

    private static void created(long club, long role, long actor) {
        jdbc.update("""
                INSERT INTO club_role_history (club_id, role_public_id, action, actor_user_id, name_after)
                SELECT ?, public_id, 'CREATED', ?, name FROM club_roles WHERE id = ?""", club, actor, role);
    }

    private static void joinRole(long club, long role) {
        jdbc.update("UPDATE clubs SET default_join_role_id = ? WHERE id = ?", role, club);
    }

    private static List<String> roles(long club) {
        return jdbc.queryForList("""
                SELECT r.name || ':' || coalesce(string_agg(p.permission, ',' ORDER BY p.permission COLLATE "C"), '')
                FROM club_roles r LEFT JOIN club_role_permissions p ON p.role_id = r.id
                WHERE r.club_id = ? GROUP BY r.id ORDER BY r.id""", String.class, club);
    }

    private static List<String> permissionRows() {
        return jdbc.queryForList("SELECT role_id || ':' || permission FROM club_role_permissions", String.class);
    }

    /** a의 권한이 b의 권한을 모두 덮는 짝 */
    private static List<String> covers() {
        return jdbc.queryForList("""
                SELECT a.id || '>' || b.id FROM club_roles a JOIN club_roles b ON a.club_id = b.club_id
                WHERE NOT EXISTS (SELECT permission FROM club_role_permissions WHERE role_id = b.id
                                  EXCEPT SELECT permission FROM club_role_permissions WHERE role_id = a.id)
                ORDER BY a.id, b.id""", String.class);
    }
}
