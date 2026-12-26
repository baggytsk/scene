package scene.club;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.common.code.Region;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.TestAuthentications;
import scene.support.TestUsers;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/**
 * {@link RequiresClubMember} · {@link RequiresClubPermission}. 아직 실제 사용처가 없어 테스트 전용 서비스로 확인한다.
 * 서비스 메서드를 직접 부르고, 인증은 회원 상태 필터가 넣는 것과 같은 값을 넣는다.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, ClubAccessTest.Guarded.class})
@TruncateTables
class ClubAccessTest {

    @TestComponent
    static class Guarded {

        @RequiresClubMember
        public String read(UUID clubId) {
            return "ok";
        }

        @RequiresClubPermission(ClubPermission.CLUB_MANAGE)
        public String manage(UUID clubId) {
            return "ok";
        }
    }

    @Autowired
    Guarded guarded;

    @Autowired
    ClubCreationService creation;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    private UUID club;
    private long ownerId;

    @BeforeEach
    void createClub() {
        ownerId = userId(TestUsers.create(jdbc, tx, UserStatus.ACTIVE));
        club = creation.create(ownerId, new ClubCreationService.NewClub(ClubType.CREW, "크루A", null, Region.SEOUL,
                java.util.Set.of(), null, false, null, false)).clubId();
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 소유자는_모두_통과한다() {
        actAs(ownerId, UserStatus.ACTIVE);
        assertThat(guarded.read(club)).isEqualTo("ok");
        assertThat(guarded.manage(club)).isEqualTo("ok");
    }

    @Test
    void 멤버_역할은_보기만_되고_권한이_없으면_403() {
        long member = joinAs("멤버");
        actAs(member, UserStatus.ACTIVE);
        assertThat(guarded.read(club)).isEqualTo("ok");
        assertThatThrownBy(() -> guarded.manage(club)).isInstanceOf(AuthorizationDeniedException.class);
    }

    @Test
    void 운영진_역할은_권한이_있다() {
        long manager = joinAs("운영진");
        actAs(manager, UserStatus.ACTIVE);
        assertThat(guarded.manage(club)).isEqualTo("ok");
    }

    @Test
    void 부원이_아니거나_대기_나간_부원은_403() {
        long outsider = userId(TestUsers.create(jdbc, tx, UserStatus.ACTIVE));
        actAs(outsider, UserStatus.ACTIVE);
        assertThatThrownBy(() -> guarded.read(club)).isInstanceOf(AuthorizationDeniedException.class);

        long pending = userId(TestUsers.create(jdbc, tx, UserStatus.ACTIVE));
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, applied_at)
                SELECT id, ?, 'PENDING', now() FROM clubs WHERE public_id = ?
                """, pending, club);
        actAs(pending, UserStatus.ACTIVE);
        assertThatThrownBy(() -> guarded.read(club)).isInstanceOf(AuthorizationDeniedException.class);

        long left = joinAs("운영진");
        jdbc.update("UPDATE club_memberships SET status = 'INACTIVE', role_id = NULL, end_reason = 'LEFT' "
                + "WHERE user_id = ?", left);
        actAs(left, UserStatus.ACTIVE);
        assertThatThrownBy(() -> guarded.manage(club)).isInstanceOf(AuthorizationDeniedException.class);
    }

    @Test
    void 정지된_소유자는_403() {
        jdbc.update("UPDATE users SET status = 'SUSPENDED' WHERE id = ?", ownerId);
        actAs(ownerId, UserStatus.ACTIVE);
        assertThatThrownBy(() -> guarded.manage(club)).isInstanceOf(AuthorizationDeniedException.class);
    }

    @Test
    void 없거나_지운_동아리는_404() {
        actAs(ownerId, UserStatus.ACTIVE);
        assertNotFound(() -> guarded.read(UUID.randomUUID()));

        jdbc.update("UPDATE clubs SET deleted_at = now(), owner_user_id = NULL, owner_status = NULL "
                + "WHERE public_id = ?", club);
        assertNotFound(() -> guarded.manage(club));
    }

    private static void assertNotFound(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(SceneException.class,
                e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.CLUB_NOT_FOUND));
    }

    private long joinAs(String roleName) {
        long user = userId(TestUsers.create(jdbc, tx, UserStatus.ACTIVE));
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                SELECT c.id, ?, 'ACTIVE', r.id, now() FROM clubs c JOIN club_roles r ON r.club_id = c.id
                WHERE c.public_id = ? AND r.name = ?
                """, user, club, roleName);
        return user;
    }

    private long userId(UUID publicId) {
        return jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, publicId);
    }

    private void actAs(long userId, UserStatus status) {
        UUID publicId = jdbc.queryForObject("SELECT public_id FROM users WHERE id = ?", UUID.class, userId);
        SecurityContextHolder.getContext().setAuthentication(TestAuthentications.of(userId, publicId, status));
    }
}
