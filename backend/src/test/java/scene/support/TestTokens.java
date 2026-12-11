package scene.support;

import java.util.UUID;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import scene.auth.ClientType;
import scene.auth.LoginSessionService;
import scene.user.UserRepository;
import scene.user.UserStatus;

/**
 * 진짜 토큰으로 로그인한 회원. 실제 서비스로 세션을 만들어 커밋하므로 서명 검증 · 회원 상태 필터 · refresh까지 그대로 탄다.
 * MockMvc · 실제 HTTP 둘 다 쓴다. {@code @Import(TestTokens.class)} + {@link TruncateTables}.
 */
@TestComponent
public class TestTokens {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final UserRepository users;
    private final LoginSessionService sessions;

    TestTokens(JdbcTemplate jdbc, TransactionTemplate tx, UserRepository users, LoginSessionService sessions) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.users = users;
        this.sessions = sessions;
    }

    public Login login(UserStatus status, ClientType client) {
        UUID userPublicId = TestUsers.create(jdbc, tx, status);
        LoginSessionService.Tokens tokens = tx.execute(
                s -> sessions.start(users.findByPublicId(userPublicId).orElseThrow(), client));
        UUID sessionPublicId = UUID.fromString(tokens.refreshToken().substring(0, tokens.refreshToken().indexOf('.')));
        return new Login(userPublicId, sessionPublicId, tokens.accessToken(), tokens.refreshToken());
    }

    /** 같은 회원으로 새 토큰. 시계를 Access 수명보다 넘긴 테스트가 쓴다 */
    public Login again(Login login, ClientType client) {
        LoginSessionService.Tokens tokens = tx.execute(
                s -> sessions.start(users.findByPublicId(login.userPublicId()).orElseThrow(), client));
        UUID sessionPublicId = UUID.fromString(tokens.refreshToken().substring(0, tokens.refreshToken().indexOf('.')));
        return new Login(login.userPublicId(), sessionPublicId, tokens.accessToken(), tokens.refreshToken());
    }

    public record Login(UUID userPublicId, UUID sessionPublicId, String accessToken, String refreshToken) {
    }
}
