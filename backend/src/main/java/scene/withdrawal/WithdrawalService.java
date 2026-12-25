package scene.withdrawal;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import scene.auth.apple.AppleRevocation;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.user.LoginProvider;
import scene.user.UserStatus;
import scene.user.WithdrawalRequested;

/**
 * 탈퇴 신청 (FN-1). 신청하면 바로 이용이 끝나고 30일 뒤 {@link WithdrawalCompletionJob}이 개인 정보를 지운다.
 * 정지된 회원도 신청할 수 있다. 직접 소유자를 넘길 수 없으므로 소유한 동아리가 있어도 받고 서비스 관리자에게 알린다.
 * 그 안에 다시 로그인하면 취소된다 ({@link scene.auth.SocialLoginService}).
 */
@Service
public class WithdrawalService {

    private static final Logger log = LoggerFactory.getLogger(WithdrawalService.class);

    private final WithdrawalStore store;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final ApplicationEventPublisher events;
    private final AppleRevocation apple;
    private final Clock clock;

    WithdrawalService(WithdrawalStore store, JdbcClient jdbc, TransactionTemplate tx,
            ApplicationEventPublisher events, AppleRevocation apple, Clock clock) {
        this.store = store;
        this.jdbc = jdbc;
        this.tx = tx;
        this.events = events;
        this.apple = apple;
        this.clock = clock;
    }

    /**
     * 신청 화면이 미리 보여 줄 것.
     *
     * @param ownedClubs 먼저 회장을 넘기거나 지워야 하는 동아리. 있으면 신청할 수 없다 (정지 회원은 할 수 있다)
     * @param events 취소되거나 지워질 내 개인 행사 (끝나지 않은 것)
     * @param reservations 취소될 내 예약 수 (정기 예약은 회장에게 넘어가므로 세지 않음)
     * @param applications 취소될 행사 신청 수
     * @param paidApplications 그중 유료
     * @param apple 애플로 가입한 회원인가 (신청 직전에 애플 확인 창을 띄운다)
     * @param completesAt 지금 신청하면 끝나는 때
     */
    public record WithdrawalPreview(List<WithdrawalClub> ownedClubs, List<WithdrawalEvent> events, int reservations,
            int applications, int paidApplications, boolean apple, Instant completesAt) {
    }

    public record WithdrawalClub(UUID clubId, String name) {
    }

    public record WithdrawalEvent(UUID eventId, String title, int applicants) {
    }

    /** @param appleDisconnected 애플 회원만: 애플 연결을 끊었나. 거짓이면 아이폰 설정에서 직접 끊도록 안내한다 */
    public record WithdrawalReceipt(Instant completesAt, @Nullable Boolean appleDisconnected) {
    }

    public WithdrawalPreview preview(long userId) {
        Instant now = clock.instant();
        Timestamp at = Timestamp.from(now);
        List<WithdrawalEvent> hosted = jdbc.sql("""
                        SELECT e.public_id, e.title,
                               (SELECT count(*) FROM event_applications a
                                WHERE a.event_id = e.id AND a.status = 'APPLIED') AS applicants
                        FROM events e
                        WHERE e.created_by_user_id = :user AND e.host_club_id IS NULL AND e.host_name IS NULL AND e.deleted_at IS NULL
                          AND e.status <> 'CANCELED' AND e.ends_at > :now
                        ORDER BY e.starts_at, e.id
                        """)
                .param("user", userId)
                .param("now", at)
                .query((rs, n) -> new WithdrawalEvent(rs.getObject("public_id", UUID.class), rs.getString("title"),
                        rs.getInt("applicants")))
                .list();
        int reservations = jdbc.sql("""
                        SELECT count(*) FROM reservations
                        WHERE owner_user_id = :user AND kind = 'RESERVATION' AND recurrence_id IS NULL
                          AND status IN ('PENDING', 'CONFIRMED')
                          -- 물품 대기는 시작일이 끝날 때까지 살아 있다
                          AND (starts_at > :now OR (status = 'PENDING' AND starts_at > CAST(:now AS timestamptz) - interval '1 day'
                               AND resource_id IN (SELECT id FROM resources WHERE kind = 'ITEM')))
                        """)
                .param("user", userId)
                .param("now", at)
                .query(Integer.class)
                .single();
        record Applied(int all, int paid) {
        }
        Applied applied = jdbc.sql("""
                        SELECT count(*) AS total, count(*) FILTER (WHERE a.price > 0) AS paid
                        FROM event_applications a JOIN events e ON e.id = a.event_id
                        WHERE a.user_id = :user AND a.status = 'APPLIED' AND e.starts_at > :now
                          AND e.status = 'PUBLISHED' AND e.deleted_at IS NULL
                        """)
                .param("user", userId)
                .param("now", at)
                .query((rs, n) -> new Applied(rs.getInt("total"), rs.getInt("paid")))
                .single();
        return new WithdrawalPreview(
                store.ownedClubs(userId).stream().map(c -> new WithdrawalClub(c.clubId(), c.name())).toList(),
                hosted, reservations, applied.all(), applied.paid(),
                !store.providerUserIds(userId, LoginProvider.APPLE.name()).isEmpty(),
                WithdrawalPeriod.completesAt(now));
    }

    /**
     * 신청을 먼저 저장하고 나서 애플 연결을 끊는다. 순서가 반대면 신청이 거절됐을 때 연결만 끊긴 계정이 남는다.
     * 애플 쪽이 실패해도 탈퇴는 그대로 간다.
     */
    public WithdrawalReceipt request(long userId, boolean deletePosts, @Nullable String appleAuthorizationCode) {
        Instant requestedAt = tx.execute(s -> save(userId, deletePosts));
        List<String> appleIds = store.providerUserIds(userId, LoginProvider.APPLE.name());
        Boolean disconnected = appleIds.isEmpty() ? null
                : appleAuthorizationCode != null && apple.revoke(appleAuthorizationCode, appleIds);
        return new WithdrawalReceipt(WithdrawalPeriod.completesAt(requestedAt), disconnected);
    }

    private Instant save(long userId, boolean deletePosts) {
        WithdrawalStore.Member member = store.lock(userId);
        if (member.status() == UserStatus.WITHDRAWAL_PENDING) {
            // 두 번 눌림: 먼저 온 신청 그대로
            return member.requestedAt();
        }
        boolean suspended = member.status() == UserStatus.SUSPENDED;
        if (member.status() != UserStatus.ACTIVE && !suspended) {
            throw new SceneException(ErrorCode.FORBIDDEN);
        }
        if (!suspended && !store.ownedClubs(userId).isEmpty()) {
            throw new SceneException(ErrorCode.OWNER_MUST_TRANSFER);
        }
        Instant now = clock.instant();
        jdbc.sql("""
                        UPDATE users SET status = 'WITHDRAWAL_PENDING', withdrawal_requested_at = :now,
                                         delete_posts_on_withdrawal = :deletePosts, updated_at = :now
                        WHERE id = :user
                        """)
                .param("now", Timestamp.from(now))
                .param("deletePosts", deletePosts)
                .param("user", userId)
                .update();
        events.publishEvent(new WithdrawalRequested(userId, now));
        store.askForNewOwner(userId, now);
        // 백업에서 되살렸을 때 다시 넣을 신청을 찾는 기록이다 (deploy/README.md 복원)
        log.info("탈퇴 신청: 회원 {} (글도 지움: {})", member.publicId(), deletePosts);
        return now;
    }
}
