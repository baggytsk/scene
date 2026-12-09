package scene.common.security;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import scene.user.UserStatus;

/**
 * 요청마다 회원 상태를 읽는 한 줄 조회 (공개 ID 유일 인덱스).
 * 서비스 트랜잭션 밖에서 읽기 한 번으로 끝나고 엔티티를 만들지 않는다.
 * 느리다고 측정되면 그때 캐시를 둔다.
 */
@Component
public class MemberStatusReader {

    private final JdbcTemplate jdbc;

    MemberStatusReader(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Member> read(UUID userPublicId) {
        return jdbc.query("SELECT id, status FROM users WHERE public_id = ?",
                (rs, row) -> new Member(rs.getLong("id"), UserStatus.valueOf(rs.getString("status"))),
                userPublicId).stream().findFirst();
    }

    public record Member(long id, UserStatus status) {
    }
}
