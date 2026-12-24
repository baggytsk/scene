package scene.report;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.security.RequiresServiceAdmin;
import scene.user.MemberSuspended;
import scene.user.UserStatus;
import scene.user.WithdrawalCompleted;

/**
 * 이용 정지 (FN-51). 막는 것은 {@code users.status}이고, 여기 행은 기간 · 사유 · 이력이다.
 * 탈퇴 대기 회원은 행만 만들고 상태는 그대로 둔다: 로그인해 탈퇴를 취소하면 정지로 돌아온다
 * ({@link scene.auth.SocialLoginService}).
 */
@Service
public class Suspensions {

    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    Suspensions(JdbcClient jdbc, ApplicationEventPublisher events, Clock clock) {
        this.jdbc = jdbc;
        this.events = events;
        this.clock = clock;
    }

    /** @param endsAt 영구면 비움 */
    public record Suspension(ReportReason reason, Instant startsAt, @Nullable Instant endsAt) {
    }

    /** 정지 안내 화면에 보일 지금 정지 */
    @Transactional(readOnly = true)
    public Optional<Suspension> current(long userId) {
        return jdbc.sql("""
                        SELECT reason, starts_at, ends_at FROM user_suspensions
                        WHERE user_id = :user AND lifted_at IS NULL
                        """)
                .param("user", userId)
                .query((rs, n) -> new Suspension(ReportReason.valueOf(rs.getString("reason")),
                        rs.getTimestamp("starts_at").toInstant(), instant(rs.getTimestamp("ends_at"))))
                .optional();
    }

    /** 정지 중이면 더 늦게 끝나는 것만: 앞의 것을 닫고 새로 만든다 */
    @Transactional(propagation = Propagation.MANDATORY)
    void suspend(long userId, SuspensionLength length, ReportReason reason, long reportId, long adminId, Instant now) {
        UserStatus status = lockMember(userId);
        if (status == UserStatus.WITHDRAWN) {
            throw new SceneException(ErrorCode.USER_NOT_FOUND);
        }
        boolean admin = jdbc.sql("SELECT EXISTS (SELECT 1 FROM service_admins WHERE user_id = :user)")
                .param("user", userId)
                .query(Boolean.class)
                .single();
        if (admin) {
            throw new SceneException(ErrorCode.SERVICE_ADMIN_PROTECTED);
        }
        Instant endsAt = length.endsAt(now);
        Optional<Suspension> before = current(userId);
        if (before.isPresent()) {
            Instant until = before.get().endsAt();
            if (until == null || (endsAt != null && !endsAt.isAfter(until))) {
                throw new SceneException(ErrorCode.ALREADY_SUSPENDED);
            }
            jdbc.sql("""
                            UPDATE user_suspensions SET lifted_at = :now, lifted_by_user_id = :admin
                            WHERE user_id = :user AND lifted_at IS NULL
                            """)
                    .param("now", Timestamp.from(now))
                    .param("admin", adminId)
                    .param("user", userId)
                    .update();
        }
        jdbc.sql("""
                        INSERT INTO user_suspensions (user_id, reason, starts_at, ends_at, report_id, suspended_by_user_id)
                        VALUES (:user, :reason, :now, :endsAt, :report, :admin)
                        """)
                .param("user", userId)
                .param("reason", reason.name())
                .param("now", Timestamp.from(now))
                .param("endsAt", endsAt == null ? null : Timestamp.from(endsAt))
                .param("report", reportId)
                .param("admin", adminId)
                .update();
        changeStatus(userId, UserStatus.ACTIVE, UserStatus.SUSPENDED, now);
        events.publishEvent(new MemberSuspended(userId, endsAt == null, now));
    }

    /** 관리자가 먼저 푼다 (잘못 처리했거나 이의를 받아들일 때) */
    @RequiresServiceAdmin
    @Transactional
    public void lift(UUID suspensionId, long adminId) {
        long userId = jdbc.sql("SELECT user_id FROM user_suspensions WHERE public_id = :id")
                .param("id", suspensionId)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.SUSPENSION_NOT_FOUND));
        Instant now = clock.instant();
        lockMember(userId);
        int lifted = jdbc.sql("""
                        UPDATE user_suspensions SET lifted_at = :now, lifted_by_user_id = :admin
                        WHERE public_id = :id AND lifted_at IS NULL
                        """)
                .param("now", Timestamp.from(now))
                .param("admin", adminId)
                .param("id", suspensionId)
                .update();
        // 이미 풀렸으면 그대로 (그 뒤 새 정지가 있을 수 있어 상태를 건드리지 않는다)
        if (lifted == 1) {
            changeStatus(userId, UserStatus.SUSPENDED, UserStatus.ACTIVE, now);
        }
    }

    /** 기간이 끝난 정지 중인 회원 */
    List<Long> due(Instant now) {
        return jdbc.sql("SELECT user_id FROM user_suspensions WHERE lifted_at IS NULL AND ends_at <= :now ORDER BY user_id")
                .param("now", Timestamp.from(now))
                .query(Long.class)
                .list();
    }

    @Transactional
    public boolean release(long userId, Instant now) {
        lockMember(userId);
        int lifted = jdbc.sql("""
                        UPDATE user_suspensions SET lifted_at = :now
                        WHERE user_id = :user AND lifted_at IS NULL AND ends_at <= :now
                        """)
                .param("now", Timestamp.from(now))
                .param("user", userId)
                .update();
        if (lifted == 1) {
            changeStatus(userId, UserStatus.SUSPENDED, UserStatus.ACTIVE, now);
        }
        return lifted == 1;
    }

    @EventListener
    void withdrawn(WithdrawalCompleted event) {
        jdbc.sql("DELETE FROM user_suspensions WHERE user_id = :user").param("user", event.userId()).update();
    }

    private UserStatus lockMember(long userId) {
        return UserStatus.valueOf(jdbc.sql("SELECT status FROM users WHERE id = :user FOR NO KEY UPDATE")
                .param("user", userId)
                .query(String.class)
                .single());
    }

    private void changeStatus(long userId, UserStatus from, UserStatus to, Instant now) {
        jdbc.sql("UPDATE users SET status = :to, updated_at = :now WHERE id = :user AND status = :from")
                .param("to", to.name())
                .param("now", Timestamp.from(now))
                .param("user", userId)
                .param("from", from.name())
                .update();
    }

    static @Nullable Instant instant(@Nullable Timestamp value) {
        return value == null ? null : value.toInstant();
    }
}
