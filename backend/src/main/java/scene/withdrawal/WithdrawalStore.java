package scene.withdrawal;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import scene.user.UserStatus;

/** 탈퇴 신청 · 완료가 함께 쓰는 읽기 · 잠금 */
@Component
class WithdrawalStore {

    private final JdbcClient jdbc;

    WithdrawalStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    record Member(long id, UUID publicId, UserStatus status, @Nullable Instant requestedAt, boolean deletePosts) {
    }

    /**
     * 내 동아리 → 내 소속 → 회원 순으로 잠근다 (가입 신청 · 나가기 · 회장 넘기기와 같은 방향).
     * 소속을 잡은 뒤에 회장인지 보므로, 그 사이 회장을 넘겨받는 일과 엇갈리지 않는다.
     * 회원 행은 {@code NO KEY}: 이 회원을 가리키는 남의 새 행(외래 키)은 막지 않는다
     */
    Member lock(long userId) {
        jdbc.sql("""
                        SELECT c.id FROM clubs c
                        WHERE c.id IN (SELECT club_id FROM club_memberships WHERE user_id = :user AND status = 'ACTIVE')
                        ORDER BY c.id FOR SHARE
                        """)
                .param("user", userId)
                .query(Long.class)
                .list();
        jdbc.sql("SELECT id FROM club_memberships WHERE user_id = :user ORDER BY club_id FOR UPDATE")
                .param("user", userId)
                .query(Long.class)
                .list();
        return jdbc.sql("""
                        SELECT id, public_id, status, withdrawal_requested_at, delete_posts_on_withdrawal
                        FROM users WHERE id = :user FOR NO KEY UPDATE
                        """)
                .param("user", userId)
                .query((rs, n) -> {
                    Timestamp requested = rs.getTimestamp("withdrawal_requested_at");
                    return new Member(rs.getLong("id"), rs.getObject("public_id", UUID.class),
                            UserStatus.valueOf(rs.getString("status")),
                            requested == null ? null : requested.toInstant(),
                            rs.getBoolean("delete_posts_on_withdrawal"));
                })
                .single();
    }

    /** 내가 회장인 동아리. 하나라도 있으면 신청도 완료도 못 한다 */
    List<OwnedClub> ownedClubs(long userId) {
        return jdbc.sql("""
                        SELECT public_id, name FROM clubs WHERE owner_user_id = :user AND deleted_at IS NULL
                        ORDER BY name, id
                        """)
                .param("user", userId)
                .query((rs, n) -> new OwnedClub(rs.getObject("public_id", UUID.class), rs.getString("name")))
                .list();
    }

    record OwnedClub(UUID clubId, String name) {
    }

    /** 이 회원의 제공자 회원 번호 (없으면 빈 목록) */
    List<String> providerUserIds(long userId, String provider) {
        return jdbc.sql("SELECT provider_user_id FROM login_methods WHERE user_id = :user AND provider = :provider")
                .param("user", userId)
                .param("provider", provider)
                .query(String.class)
                .list();
    }
}
