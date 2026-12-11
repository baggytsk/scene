package scene.club;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.common.batch.BatchRuns;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestUsers;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 가입 신청 만료 일괄 처리 · 실행 기록 · ShedLock. 일정은 꺼져 있어 작업 메서드를 직접 부른다 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class ApplicationExpiryJobTest {

    @Autowired
    ApplicationExpiryJob job;

    @Autowired
    BatchRuns batchRuns;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    MutableClock clock;

    @Autowired
    ApplicationContext context;

    @Test
    void 삼십일_지난_대기만_만료되고_이력과_알림이_남는다() {
        long club = club();
        long fresh = pending(club, days(29));
        long expired = pending(club, days(31));
        long active = member(club);

        assertThat(job.expireAll()).isEqualTo(1);

        assertThat(status(club, fresh)).isEqualTo("PENDING");
        assertThat(status(club, active)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForMap("SELECT status, end_reason, role_id FROM club_memberships WHERE user_id = ?",
                expired)).containsEntry("status", "INACTIVE").containsEntry("end_reason", "EXPIRED");
        assertThat(jdbc.queryForList("SELECT action FROM membership_history WHERE user_id = ?", String.class, expired))
                .containsExactly("EXPIRED");
        assertThat(jdbc.queryForObject("SELECT actor_user_id FROM membership_history WHERE user_id = ?", Long.class,
                expired)).isNull();
        assertThat(jdbc.queryForList("SELECT user_id FROM notifications WHERE type = 'CLUB_EXPIRED'", Long.class))
                .containsExactly(expired);
    }

    @Test
    void 만료된_지_7일이_넘었거나_지운_동아리_탈퇴한_회원이면_알림_없이_상태만() {
        long club = club();
        long old = pending(club, days(38));
        long recent = pending(club, days(36));
        long withdrawn = pending(club, days(31));
        jdbc.update("UPDATE users SET status = 'WITHDRAWN', nickname = NULL WHERE id = ?", withdrawn);
        long gone = club();
        long inGone = pending(gone, days(31));
        jdbc.update("""
                UPDATE clubs SET deleted_at = now(), owner_user_id = NULL, owner_status = NULL WHERE id = ?""", gone);

        assertThat(job.expireAll()).isEqualTo(4);

        assertThat(status(club, old)).isEqualTo("INACTIVE");
        assertThat(status(gone, inGone)).isEqualTo("INACTIVE");
        assertThat(jdbc.queryForList("SELECT user_id FROM notifications", Long.class)).containsExactly(recent);
    }

    @Test
    void 다시_돌려도_결과가_같고_묶음을_넘겨_끝까지_간다() {
        long club = club();
        int many = ApplicationExpiryJob.CHUNK * 2 + 5;
        for (int i = 0; i < many; i++) {
            pending(club, days(31));
        }

        assertThat(job.expireAll()).isEqualTo(many);
        assertThat(job.expireAll()).isZero();
        assertThat(count("club_memberships WHERE status = 'PENDING'")).isZero();
        assertThat(count("membership_history WHERE action = 'EXPIRED'")).isEqualTo(many);
        assertThat(count("notifications")).isEqualTo(many);
    }

    @Test
    void 실행은_batch_runs에_남고_곧바로_다시_부르면_잠금으로_건너뛴다() {
        long club = club();
        pending(club, days(31));

        job.run();
        job.run();

        assertThat(jdbc.queryForList("SELECT * FROM batch_runs")).singleElement().satisfies(run -> {
            assertThat(run).containsEntry("job", ApplicationExpiryJob.JOB).containsEntry("processed", 1)
                    .containsEntry("result", "SUCCESS");
            assertThat(run.get("finished_at")).isNotNull();
        });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM shedlock WHERE name = ?", Long.class,
                ApplicationExpiryJob.JOB)).isEqualTo(1);
    }

    @Test
    void 작업이_터지면_FAILED로_남고_예외는_밖으로_나오지_않는다() {
        assertThatCode(() -> batchRuns.run("test-fail", () -> {
            throw new IllegalStateException("x".repeat(600));
        })).doesNotThrowAnyException();

        Map<String, Object> run = jdbc.queryForMap("SELECT * FROM batch_runs WHERE job = 'test-fail'");
        assertThat(run).containsEntry("result", "FAILED").containsEntry("processed", null);
        assertThat((String) run.get("error")).startsWith("java.lang.IllegalStateException: xxx").hasSize(500);
    }

    @Test
    void 테스트에서는_일정이_꺼져_있다() {
        assertThat(context.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();
    }

    // ── 도우미 ──

    private Instant days(int ago) {
        return clock.instant().minus(Duration.ofDays(ago));
    }

    /** 소유자 한 명과 역할 하나만 있는 동아리 (SQL로 바로) */
    private long club() {
        long owner = userId(TestUsers.create(jdbc, tx, UserStatus.ACTIVE));
        return tx.execute(s -> {
            long id = jdbc.queryForObject("""
                    INSERT INTO clubs (type, name, region, owner_user_id, owner_status, join_policy)
                    VALUES ('CREW', ?, 'SEOUL', ?, 'ACTIVE', 'APPROVAL') RETURNING id""", Long.class,
                    "크루" + UUID.randomUUID().toString().substring(0, 6), owner);
            long role = jdbc.queryForObject("INSERT INTO club_roles (club_id, name) VALUES (?, '멤버') RETURNING id",
                    Long.class, id);
            jdbc.update("""
                    INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                    VALUES (?, ?, 'ACTIVE', ?, now())""", id, owner, role);
            jdbc.update("UPDATE clubs SET default_join_role_id = ? WHERE id = ?", role, id);
            return id;
        });
    }

    private long pending(long club, Instant appliedAt) {
        long user = userId(TestUsers.create(jdbc, tx, UserStatus.ACTIVE));
        jdbc.update("INSERT INTO club_memberships (club_id, user_id, status, applied_at) VALUES (?, ?, 'PENDING', ?)",
                club, user, Timestamp.from(appliedAt));
        return user;
    }

    private long member(long club) {
        long user = userId(TestUsers.create(jdbc, tx, UserStatus.ACTIVE));
        jdbc.update("""
                INSERT INTO club_memberships (club_id, user_id, status, role_id, joined_at)
                SELECT ?, ?, 'ACTIVE', default_join_role_id, now() FROM clubs WHERE id = ?""", club, user, club);
        return user;
    }

    private String status(long club, long user) {
        return jdbc.queryForObject("SELECT status FROM club_memberships WHERE club_id = ? AND user_id = ?",
                String.class, club, user);
    }

    private long count(String fromWhere) {
        return jdbc.queryForObject("SELECT count(*) FROM " + fromWhere, Long.class);
    }

    private long userId(UUID publicId) {
        return jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, publicId);
    }
}
