package scene.reservation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.notification.Fixtures;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestUsers;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 예약 시작 · 종료 10분 전 알림. 일정은 꺼져 있어 작업 메서드를 직접 부른다 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@TruncateTables
@ExtendWith(MutableClock.Reset.class)
class ReservationReminderJobTest {

    @Autowired
    ReservationReminderJob job;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    MutableClock clock;

    @Test
    void 시작_10분_안이면_담당자와_함께하는_사람에게_한_번씩_읽음으로() {
        Fixtures f = new Fixtures(jdbc, tx);
        long owner = user();
        long friend = user();
        long club = f.club("크루", owner);
        f.join(club, friend);
        long reservation = f.reservation(club, f.resource(club, "큰방"), owner, now().plus(Duration.ofMinutes(5)));
        f.participant(club, reservation, friend);

        assertThat(remind()).isEqualTo(1);
        assertThat(remind()).isEqualTo(1);

        assertThat(jdbc.queryForList("SELECT user_id FROM notifications WHERE type = 'RESERVATION_STARTING'",
                Long.class)).containsExactlyInAnyOrder(owner, friend);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE read_at IS NULL", Long.class))
                .isZero();
        assertThat(jdbc.queryForList("SELECT push_status FROM notifications", String.class)).containsOnly("WAITING");
    }

    @Test
    void 종료_10분_안이면_끝나요_알림() {
        Fixtures f = new Fixtures(jdbc, tx);
        long owner = user();
        long club = f.club("크루", owner);
        f.reservation(club, f.resource(club, "큰방"), owner, now().minus(Duration.ofMinutes(55)));

        tx.execute(s -> job.remind());

        assertThat(jdbc.queryForList("SELECT type FROM notifications", String.class))
                .containsExactly("RESERVATION_ENDING");
    }

    @Test
    void 십분_밖_대기_취소_차단_나간_사람_10분_안쪽에_만든_예약은_시작_알림이_없다() {
        Fixtures f = new Fixtures(jdbc, tx);
        long owner = user();
        long left = user();
        long club = f.club("크루", owner);
        long resource = f.resource(club, "큰방");
        f.join(club, left);
        f.reservation(club, resource, owner, now().plus(Duration.ofMinutes(11)));
        long pending = f.reservation(club, resource, owner, now().plus(Duration.ofMinutes(5)).plus(Duration.ofHours(3)));
        jdbc.update("UPDATE reservations SET status = 'PENDING', decided_by_user_id = NULL, decided_at = NULL, "
                + "starts_at = ?, ends_at = ? WHERE id = ?", java.sql.Timestamp.from(now().plus(Duration.ofMinutes(5))),
                java.sql.Timestamp.from(now().plus(Duration.ofMinutes(90))), pending);
        long late = f.reservation(club, f.resource(club, "작은방"), owner, now().plus(Duration.ofMinutes(5)));
        jdbc.update("UPDATE reservations SET created_at = ? WHERE id = ?",
                java.sql.Timestamp.from(now().minus(Duration.ofMinutes(1))), late);
        long withLeft = f.reservation(club, f.resource(club, "셋째방"), owner, now().plus(Duration.ofMinutes(7)));
        f.participant(club, withLeft, left);
        jdbc.update("UPDATE club_memberships SET status = 'INACTIVE', role_id = NULL, end_reason = 'LEFT' "
                + "WHERE user_id = ?", left);

        tx.execute(s -> job.remind());

        assertThat(jdbc.queryForList("SELECT target_id FROM notifications", Long.class)).containsExactly(withLeft);
        assertThat(jdbc.queryForList("SELECT user_id FROM notifications", Long.class)).containsExactly(owner);
    }

    @Test
    void 알림을_만든_때만_실행_기록이_남는다() {
        job.run();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM batch_runs", Long.class)).isZero();
    }

    private int remind() {
        Integer count = tx.execute(s -> job.remind());
        return count;
    }

    private Instant now() {
        return clock.instant();
    }

    private long user() {
        UUID publicId = TestUsers.create(jdbc, tx, UserStatus.ACTIVE);
        return jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, publicId);
    }
}
