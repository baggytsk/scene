package scene.withdrawal;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.auth.SessionCleanupJob;
import scene.event.ApplicantInfoCleanupJob;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestUsers;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 보유 기간이 지난 정보: 행사 신청자 정보 · 입금 계좌 · 로그인 기록 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class RetentionJobsTest {

    private static final Duration MONTH = Duration.ofDays(30);

    @Autowired
    ApplicantInfoCleanupJob applicants;
    @Autowired
    SessionCleanupJob sessions;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    MutableClock clock;

    @Test
    void 행사가_끝나거나_취소된_지_30일이면_신청자_정보와_계좌만_비운다() {
        long user = user();
        Instant now = clock.instant();
        long due = event(user, now.minus(MONTH), null, null);
        long notYet = event(user, now.minus(MONTH).plusSeconds(60), null, null);
        long canceled = event(user, now.plus(MONTH), now.minus(MONTH), null);
        long canceledLater = event(user, now.plus(MONTH), now.minus(MONTH).plusSeconds(60), null);
        long deleted = event(user, now.plus(MONTH), null, now.minus(MONTH));

        applicants.run();

        for (long event : new long[] {due, canceled, deleted}) {
            assertThat(kept(event)).as("행사 " + event).isFalse();
        }
        for (long event : new long[] {notYet, canceledLater}) {
            assertThat(kept(event)).as("행사 " + event).isTrue();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_applications", Integer.class)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT processed FROM batch_runs", Integer.class)).isEqualTo(6);
        // 곧바로 다시 돌리면 1분 잠금(ShedLock)에 걸려 건너뛴다
        jdbc.update("UPDATE shedlock SET lock_until = locked_at");
        applicants.run();
        assertThat(jdbc.queryForObject("SELECT processed FROM batch_runs ORDER BY id DESC LIMIT 1", Integer.class)).isZero();
    }

    @Test
    void 끊기거나_만료된_지_30일_지난_로그인_기록만_지운다() {
        long user = user();
        Instant now = clock.instant();
        session(user, 1, now.plus(MONTH), null);
        session(user, 2, now.minus(MONTH).plusSeconds(60), null);
        session(user, 3, now.minus(MONTH), null);
        session(user, 4, now.plus(MONTH), now.minus(MONTH));
        session(user, 5, now.plus(MONTH), now.minus(MONTH).plusSeconds(60));

        sessions.run();

        assertThat(jdbc.queryForList("SELECT get_byte(refresh_hash, 0) FROM login_sessions ORDER BY id", Integer.class))
                .containsExactly(1, 2, 5);
    }

    private long user() {
        return jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class,
                TestUsers.create(jdbc, tx, UserStatus.ACTIVE));
    }

    private void session(long user, int mark, Instant expires, Instant revoked) {
        byte[] hash = new byte[32];
        hash[0] = (byte) mark;
        jdbc.update("""
                INSERT INTO login_sessions (user_id, client, refresh_hash, refreshed_at, refresh_expires_at, expires_at,
                                            revoked_at, revoke_reason) VALUES (?, 'APP', ?, now(), ?, ?, ?, ?)""", user, hash,
                Timestamp.from(expires), Timestamp.from(expires), revoked == null ? null : Timestamp.from(revoked),
                revoked == null ? null : "LOGOUT");
    }

    private long event(long user, Instant endsAt, Instant canceledAt, Instant deletedAt) {
        long event = jdbc.queryForObject("""
                INSERT INTO events (created_by_user_id, status, kind, title, starts_at, ends_at, region, place_name, address,
                                    paid, apply_method, published_at, canceled_at, deleted_at)
                VALUES (?, ?, 'JAM', '행사', ?, ?, 'SEOUL', '장소', '주소', true, 'IN_APP', now(), ?, ?) RETURNING id""",
                Long.class, user, canceledAt == null ? "PUBLISHED" : "CANCELED",
                Timestamp.from(endsAt.minus(Duration.ofHours(1))), Timestamp.from(endsAt),
                canceledAt == null ? null : Timestamp.from(canceledAt), deletedAt == null ? null : Timestamp.from(deletedAt));
        jdbc.update("INSERT INTO event_application_forms (event_id, bank_name, account_number, account_holder) VALUES (?, '은행', '1', '나')",
                event);
        long ticket = jdbc.queryForObject("INSERT INTO event_ticket_types (event_id, position, name, price) VALUES (?, 0, '일반', 1) RETURNING id",
                Long.class, event);
        jdbc.update("""
                INSERT INTO event_applications (event_id, ticket_type_id, user_id, price, contact, affiliation, depositor_name,
                                                answers, consent_version, applied_at)
                VALUES (?, ?, ?, 1, '010', '소속', '입금자', '{"q":"답"}', '1', now())""", event, ticket, user);
        return event;
    }

    /** 신청자 정보와 계좌가 함께 남아 있나 (한쪽만 남으면 실패) */
    private boolean kept(long event) {
        boolean info = jdbc.queryForObject("""
                SELECT contact IS NOT NULL OR affiliation IS NOT NULL OR depositor_name IS NOT NULL OR answers IS NOT NULL
                FROM event_applications WHERE event_id = ?""", Boolean.class, event);
        boolean account = jdbc.queryForObject(
                "SELECT account_number IS NOT NULL OR account_holder IS NOT NULL FROM event_application_forms WHERE event_id = ?",
                Boolean.class, event);
        assertThat(info).isEqualTo(account);
        return info;
    }
}
