package scene.withdrawal;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import scene.auth.kakao.KakaoClient;
import scene.auth.kakao.KakaoLoginException;
import scene.club.OwnerSuccession;
import scene.common.batch.BatchRuns;
import scene.user.LoginProvider;
import scene.user.UserStatus;
import scene.user.WithdrawalCompleted;
import scene.user.WithdrawalPeriod;
import scene.user.WithdrawalRequested;

/**
 * 신청한 지 30일이 지난 회원의 개인 정보를 지운다. <b>되돌릴 수 없다.</b>
 *
 * <p>회원 한 명 = 트랜잭션 하나. 행을 잠근 뒤 아직 탈퇴 대기이고 30일이 지났는지 다시 보므로, 그 순간 로그인해 취소한 회원은
 * 지우지 않는다. 한 명이 실패해도 나머지는 계속하고, 끝에 실패로 남긴다 (다음 날 다시).
 */
@Component
public class WithdrawalCompletionJob {

    static final String JOB = "withdrawal-completion";
    private static final Logger log = LoggerFactory.getLogger(WithdrawalCompletionJob.class);

    private final WithdrawalStore store;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final ApplicationEventPublisher events;
    private final OwnerSuccession succession;
    private final KakaoClient kakao;
    private final BatchRuns batchRuns;
    private final Clock clock;

    WithdrawalCompletionJob(WithdrawalStore store, JdbcClient jdbc, TransactionTemplate tx,
            ApplicationEventPublisher events, OwnerSuccession succession, KakaoClient kakao, BatchRuns batchRuns, Clock clock) {
        this.store = store;
        this.jdbc = jdbc;
        this.tx = tx;
        this.events = events;
        this.succession = succession;
        this.kakao = kakao;
        this.batchRuns = batchRuns;
        this.clock = clock;
    }

    /** 매일 04:50 (서울). 시각은 {@link WithdrawalPeriod#RUNS_AT}과 함께 바꾼다 */
    @Scheduled(cron = "0 50 4 * * *", zone = "Asia/Seoul")
    @SchedulerLock(name = JOB, lockAtLeastFor = "PT1M")
    public void run() {
        batchRuns.run(JOB, this::completeAll);
    }

    int completeAll() {
        remindOwners();
        List<Long> due = jdbc.sql("""
                        SELECT id FROM users
                        WHERE status = 'WITHDRAWAL_PENDING' AND withdrawal_requested_at <= :cutoff ORDER BY id
                        """)
                .param("cutoff", Timestamp.from(clock.instant().minus(WithdrawalPeriod.GRACE)))
                .query(Long.class)
                .list();
        int done = 0;
        int failed = 0;
        for (long userId : due) {
            try {
                if (Boolean.TRUE.equals(tx.execute(s -> complete(userId)))) {
                    done++;
                }
            } catch (RuntimeException e) {
                failed++;
                log.error("탈퇴 완료 실패: 회원 내부 번호 {}", userId, e);
            }
        }
        if (failed > 0) {
            throw new IllegalStateException("탈퇴 완료 " + done + "명, 실패 " + failed + "명");
        }
        return done;
    }

    private void remindOwners() {
        Instant now = clock.instant();
        List<Long> owners = jdbc.sql("""
                        SELECT u.id FROM users u
                        WHERE u.status = 'WITHDRAWAL_PENDING' AND u.withdrawal_requested_at <= :since
                          AND u.withdrawal_requested_at > :due
                          AND EXISTS (SELECT 1 FROM clubs c WHERE c.owner_user_id = u.id AND c.deleted_at IS NULL)
                        """)
                .param("since", Timestamp.from(now.minus(WithdrawalPeriod.REMIND_OWNER_AFTER)))
                .param("due", Timestamp.from(now.minus(WithdrawalPeriod.GRACE)))
                .query(Long.class)
                .list();
        for (long owner : owners) {
            tx.executeWithoutResult(s -> store.askForNewOwner(owner, now));
        }
    }

    private boolean complete(long userId) {
        Instant now = clock.instant();
        List<Long> owned = succession.lockOwned(userId);
        WithdrawalStore.Member member = store.lock(userId);
        if (member.status() != UserStatus.WITHDRAWAL_PENDING
                || member.requestedAt().plus(WithdrawalPeriod.GRACE).isAfter(now)) {
            return false;
        }
        succession.handOver(owned, userId, now);
        if (!store.ownedClubs(userId).isEmpty()) {
            throw new IllegalStateException("동아리를 넘길 활동 회원이 없어 완료하지 못함");
        }
        // 신청 때 정리한 것을 한 번 더: 운영자가 대신 신청을 넣은 회원은 여기서 처음 정리된다
        events.publishEvent(new WithdrawalRequested(userId, now));
        events.publishEvent(new WithdrawalCompleted(userId, member.deletePosts(), now));
        // 회원 행을 잠근 채 끊는다: 그 사이 온 로그인은 기다렸다가 새 가입으로 간다.
        // DB 정리를 모두 해 본 뒤에 끊어서, 정리가 실패한 회원의 연결만 먼저 끊기지 않게
        unlinkKakao(member, now);
        jdbc.sql("DELETE FROM login_methods WHERE user_id = :user").param("user", userId).update();
        jdbc.sql("DELETE FROM terms_agreements WHERE user_id = :user").param("user", userId).update();
        jdbc.sql("DELETE FROM service_admins WHERE user_id = :user").param("user", userId).update();
        jdbc.sql("""
                        UPDATE users
                        SET status = 'WITHDRAWN', nickname = NULL, nickname_changed_at = NULL, bio = NULL,
                            real_name = NULL, real_name_corrected_at = NULL, real_name_verified_at = NULL,
                            profile_photo_id = NULL, push_enabled = false, withdrawal_requested_at = NULL,
                            delete_posts_on_withdrawal = false, updated_at = :now
                        WHERE id = :user
                        """)
                .param("now", Timestamp.from(now))
                .param("user", userId)
                .update();
        log.info("탈퇴 완료: 회원 {}", member.publicId());
        return true;
    }

    private void unlinkKakao(WithdrawalStore.Member member, Instant now) {
        for (String kakaoUserId : store.providerUserIds(member.id(), LoginProvider.KAKAO.name())) {
            try {
                kakao.unlink(kakaoUserId);
            } catch (KakaoLoginException e) {
                if (now.isBefore(member.requestedAt().plus(WithdrawalPeriod.UNLINK_GIVE_UP))) {
                    throw e;
                }
                log.warn("카카오 연결을 끊지 못한 채 탈퇴 완료: 회원 {} ({})", member.publicId(), e.getMessage());
            }
        }
    }
}
