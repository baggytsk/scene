package scene.club;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.common.code.Region;
import scene.support.TestUsers;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 지연 외래 키를 IMMEDIATE로 검사한 뒤 되돌리지 않으면, 같은 트랜잭션의 다음 만들기가 1단계에서 거부된다 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TruncateTables
class ClubCreationTransactionTest {

    @Autowired
    ClubCreationService creation;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    @Test
    void 한_트랜잭션에서_두_번_만들어도_된다() {
        UUID user = TestUsers.create(jdbc, tx, UserStatus.ACTIVE);
        long userId = jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, user);

        tx.executeWithoutResult(s -> {
            creation.create(userId, crew("크루A"));
            creation.create(userId, crew("크루B"));
        });

        assertThat(jdbc.queryForObject("SELECT count(*) FROM clubs WHERE default_join_role_id IS NOT NULL",
                Long.class)).isEqualTo(2);
    }

    private static ClubCreationService.NewClub crew(String name) {
        return new ClubCreationService.NewClub(ClubType.CREW, name, null, Region.SEOUL, Set.of(), null, false, null, false);
    }
}
