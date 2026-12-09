package scene.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.user.User;
import scene.user.UserRepository;
import scene.user.UserStatus;

/**
 * 로그인 세션 시작 · Refresh 회전 · 로그아웃 (ADR-008).
 *
 * <p>회전 · 로그아웃은 세션 행을 잠그고 그 행만 바꾼다. 같은 세션의 요청은 잠금에서 한 줄로 선다.
 * 거절은 예외가 아니라 결과로 돌려준다: 예외를 던지면 롤백돼 재사용 감지로 끊은 세션이 되살아난다.
 */
@Service
public class LoginSessionService {

    private static final Logger log = LoggerFactory.getLogger(LoginSessionService.class);

    private final LoginSessionRepository sessions;
    private final UserRepository users;
    private final AccessTokens accessTokens;
    private final Clock clock;

    LoginSessionService(LoginSessionRepository sessions, UserRepository users, AccessTokens accessTokens,
            Clock clock) {
        this.sessions = sessions;
        this.users = users;
        this.accessTokens = accessTokens;
        this.clock = clock;
    }

    /** 로그인 성공 뒤 새 세션과 첫 토큰. 소셜 로그인이 부른다 */
    @Transactional
    public Tokens start(User user, ClientType client) {
        byte[] secret = RefreshToken.newSecret();
        LoginSession session = sessions.saveAndFlush(
                LoginSession.start(user.getId(), client, RefreshToken.hash(secret), clock.instant()));
        RefreshToken refresh = new RefreshToken(session.getPublicId(), secret);
        return tokens(user.getPublicId(), session, refresh);
    }

    /**
     * Refresh 토큰으로 새 토큰을 받는다.
     *
     * @param sentBy 토큰이 온 곳의 클라이언트 (쿠키 = 웹, 본문 = 앱). 세션의 클라이언트와 다르면 거절
     */
    @Transactional
    public RefreshResult refresh(String tokenValue, ClientType sentBy) {
        Optional<RefreshToken> parsed = RefreshToken.parse(tokenValue);
        if (parsed.isEmpty()) {
            return new RefreshResult.Rejected();
        }
        RefreshToken presented = parsed.get();
        Optional<LoginSession> found = sessions.findForUpdate(presented.sessionPublicId());
        if (found.isEmpty()) {
            return new RefreshResult.Rejected();
        }
        LoginSession session = found.get();
        Instant now = clock.instant();
        if (session.getClient() != sentBy || session.isClosed(now)) {
            return new RefreshResult.Rejected();
        }
        User user = users.findById(session.getUserId()).orElseThrow();
        if (user.getStatus() == UserStatus.WITHDRAWN) {
            return new RefreshResult.Rejected();
        }
        RefreshToken next = RefreshToken.generate(session.getPublicId());
        switch (session.match(presented.hash(), now)) {
            case CURRENT -> session.rotate(next.hash(), now);
            case GRACE -> session.reissueInGrace(next.hash());
            case EXPIRED -> {
                return new RefreshResult.Rejected();
            }
            case REUSED -> {
                session.revoke(RevokeReason.REUSE_DETECTED, now);
                warnReuse(user.getPublicId(), session, now);
                return new RefreshResult.ReuseDetected();
            }
        }
        return new RefreshResult.Rotated(session.getClient(), tokens(user.getPublicId(), session, next));
    }

    /**
     * 그 기기의 세션을 끊는다. 결과를 알려 주지 않는다(언제나 성공처럼).
     * 이미 끊긴 세션은 바꾸지 않는다 (재사용 감지 기록을 덮지 않게).
     */
    @Transactional
    public void logout(String tokenValue, ClientType sentBy) {
        Optional<RefreshToken> parsed = RefreshToken.parse(tokenValue);
        if (parsed.isEmpty()) {
            return;
        }
        Optional<LoginSession> found = sessions.findForUpdate(parsed.get().sessionPublicId());
        if (found.isEmpty()) {
            return;
        }
        LoginSession session = found.get();
        Instant now = clock.instant();
        if (session.getClient() != sentBy || session.isClosed(now)) {
            return;
        }
        if (session.holds(parsed.get().hash())) {
            session.revoke(RevokeReason.LOGOUT, now);
        } else {
            session.revoke(RevokeReason.REUSE_DETECTED, now);
            UUID userPublicId = users.findById(session.getUserId()).map(User::getPublicId).orElse(null);
            warnReuse(userPublicId, session, now);
        }
    }

    private Tokens tokens(UUID userPublicId, LoginSession session, RefreshToken refresh) {
        AccessTokens.Issued access = accessTokens.issue(userPublicId, session.getPublicId());
        return new Tokens(access.token(), access.expiresAt(), refresh.value(), session.getRefreshExpiresAt());
    }

    private static void warnReuse(UUID userPublicId, LoginSession session, Instant now) {
        log.warn("Refresh 토큰 재사용 감지, 세션을 끊음: 회원 {} 세션 {} (마지막 회전 뒤 {}초)",
                userPublicId, session.getPublicId(), Duration.between(session.getRefreshedAt(), now).toSeconds());
    }

    /** 발급한 토큰. 웹은 쿠키로, 앱은 본문으로 내보낸다 */
    public record Tokens(String accessToken, Instant accessTokenExpiresAt, String refreshToken,
            Instant refreshTokenExpiresAt) {

        @Override
        public String toString() {
            return "Tokens[accessTokenExpiresAt=" + accessTokenExpiresAt + "]";
        }
    }

    public sealed interface RefreshResult {

        record Rotated(ClientType client, Tokens tokens) implements RefreshResult {
        }

        /** 다시 로그인해야 함 (형식 오류 · 없는 세션 · 끊긴 세션 · 만료 · 클라이언트 불일치) */
        record Rejected() implements RefreshResult {
        }

        /** 이미 쓴 토큰이 와서 세션을 끊음 (커밋됨) */
        record ReuseDetected() implements RefreshResult {
        }
    }
}
