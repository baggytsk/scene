package scene.club;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 테스트 학교. 학교는 기준 데이터라 {@code TruncateTables}가 비우지 않으므로, 이름을 {@code T-}로 시작하게 만들고
 * 테스트 뒤에 그 동아리와 함께 지운다.
 */
final class ClubTestSchools {

    private ClubTestSchools() {
    }

    static UUID create(JdbcTemplate jdbc, String name) {
        return jdbc.queryForObject("INSERT INTO schools (name, region) VALUES (?, 'SEOUL') RETURNING public_id", UUID.class, name);
    }

    /** 테스트 학교를 가리키는 동아리부터 비운다 (TruncateTables는 이 뒤에 돈다) */
    static void delete(JdbcTemplate jdbc) {
        jdbc.execute("TRUNCATE clubs CASCADE");
        jdbc.update("DELETE FROM schools WHERE name LIKE 'T-%'");
    }
}
