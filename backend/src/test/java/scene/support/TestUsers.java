package scene.support;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import scene.user.UserStatus;

/**
 * 테스트 회원을 만들어 커밋한다. API 테스트는 롤백하지 않으므로 {@link TruncateTables}와 함께 쓴다.
 */
public final class TestUsers {

    private TestUsers() {
    }

    /** 닉네임은 테스트마다 다르게, 탈퇴 완료는 개인 정보 없이. 공개 ID를 돌려준다 */
    public static UUID create(JdbcTemplate jdbc, TransactionTemplate tx, UserStatus status) {
        String nickname = status == UserStatus.WITHDRAWN ? null : "t" + UUID.randomUUID().toString().substring(0, 8);
        return tx.execute(s -> jdbc.queryForObject(
                "INSERT INTO users (status, nickname) VALUES (?, ?) RETURNING public_id",
                UUID.class, status.name(), nickname));
    }
}
