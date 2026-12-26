package scene.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.notification.push.PushResult;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 푸시 발송 작업. 일정은 꺼져 있어 한 번 실행을 직접 부르고, 보내는 곳은 가짜 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class, TestTokens.class, FakePushSender.class})
@TruncateTables
@ExtendWith(MutableClock.Reset.class)
class PushSendJobTest {

    @Autowired
    PushSendJob job;

    @Autowired
    FakePushSender sender;

    @Autowired
    NotificationWriter writer;

    @Autowired
    NotificationChoices choices;

    @Autowired
    TestTokens testTokens;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    MutableClock clock;

    @AfterEach
    void resetSender() {
        sender.reset();
    }

    @Test
    void 기다리는_알림을_살아_있는_기기로_보내고_SENT() {
        Member me = member("ExponentPushToken[a]");
        long club = new Fixtures(jdbc, tx).club("우리크루", me.id());
        notify(me.id(), club);

        assertThat(job.sendOnce()).isEqualTo(1);

        assertThat(pushStatus()).containsExactly("SENT");
        assertThat(sender.calls).singleElement().satisfies(call -> assertThat(call).singleElement()
                .satisfies(m -> {
                    assertThat(m.token()).isEqualTo("ExponentPushToken[a]");
                    assertThat(m.title()).isEqualTo("우리크루");
                    assertThat(m.body()).isEqualTo("가입이 승인됐어요");
                    assertThat(m.data()).containsKey("notificationId");
                    assertThat(((Map<?, ?>) m.data().get("target")).get("kind")).isEqualTo("CLUB");
                }));
        assertThat(job.sendOnce()).isZero();
    }

    @Test
    void 설정을_끈_회원_기기가_없는_회원_한_시간_지난_알림은_보내지_않고_SKIPPED() {
        Member off = member("ExponentPushToken[off]");
        jdbc.update("UPDATE users SET push_enabled = false WHERE id = ?", off.id());
        long noDevice = userId(testTokens.login(UserStatus.ACTIVE, ClientType.APP));
        Member stale = member("ExponentPushToken[stale]");
        long club = new Fixtures(jdbc, tx).club("크루", off.id());
        notify(off.id(), club);
        notify(noDevice, club);
        clock.advance(Duration.ofHours(-2));
        notify(stale.id(), club);
        clock.advance(Duration.ofHours(2));

        assertThat(job.sendOnce()).isEqualTo(3);

        assertThat(pushStatus()).containsOnly("SKIPPED").hasSize(3);
        assertThat(sender.calls).isEmpty();
        assertThat(count("notifications")).isEqualTo(3);
    }

    @Test
    void 환불할_신청_취소는_행사_소식을_꺼도_푸시한다() {
        Member me = member("ExponentPushToken[me]");
        choices.choose(me.id(), NotificationCategory.EVENT_NEWS, false);
        Instant starts = clock.instant().plus(Duration.ofDays(3));
        long event = jdbc.queryForObject("""
                INSERT INTO events (created_by_user_id, status, kind, title, starts_at, ends_at, region, place_name, address,
                                    paid, apply_method, published_at)
                VALUES (?, 'PUBLISHED', 'BATTLE', '배틀', ?, ?, 'SEOUL', '홀', '서울', true, 'IN_APP', now()) RETURNING id""",
                Long.class, me.id(), Timestamp.from(starts), Timestamp.from(starts.plus(Duration.ofHours(2))));
        for (NotificationType type : List.of(NotificationType.EVENT_CANCELED, NotificationType.EVENT_APPLICATION_CANCELED)) {
            tx.executeWithoutResult(s -> writer.write(List.of(me.id()), type, NotificationTarget.event(event), null, null,
                    clock.instant()));
        }

        job.sendOnce();

        assertThat(pushStatus()).containsExactly("SKIPPED", "SENT");
        assertThat(sender.calls).singleElement().satisfies(call -> assertThat(call).singleElement()
                .satisfies(m -> assertThat(m.body()).endsWith("유료 신청을 취소했어요 (환불 대상)")));
    }

    @Test
    void 끈_종류만_푸시하지_않고_알림함에는_남긴다() {
        Member me = member("ExponentPushToken[me]");
        Member other = member("ExponentPushToken[other]");
        Fixtures f = new Fixtures(jdbc, tx);
        long club = f.club("크루", me.id());
        long reservation = f.reservation(club, f.resource(club, "큰방"), me.id(), clock.instant().plus(Duration.ofDays(1)));
        choices.choose(me.id(), NotificationCategory.RESERVATION, false);
        // 행사 소식을 끈 것은 예약 알림과 상관없다
        choices.choose(other.id(), NotificationCategory.EVENT_NEWS, false);
        tx.executeWithoutResult(s -> writer.write(List.of(me.id(), other.id()), NotificationType.RESERVATION_CONFIRMED,
                NotificationTarget.reservation(reservation), null, null, clock.instant()));
        notify(me.id(), club);

        job.sendOnce();

        assertThat(sender.calls).singleElement().satisfies(call -> assertThat(call)
                .extracting(m -> m.token() + " " + m.body().contains("승인"))
                .containsExactlyInAnyOrder("ExponentPushToken[other] false", "ExponentPushToken[me] true"));
        assertThat(count("notifications WHERE user_id = " + me.id())).isEqualTo(2);
        assertThat(count("notifications WHERE push_status = 'SKIPPED'")).isEqualTo(1);

        // 서버를 앞 버전으로 되돌려 모르는 종류가 남아도 멈추지 않는다
        jdbc.update("UPDATE notification_choices SET category = 'FROM_NEWER_SERVER' WHERE user_id = ?", me.id());
        tx.executeWithoutResult(s -> writer.write(List.of(me.id()), NotificationType.RESERVATION_CANCELED,
                NotificationTarget.reservation(reservation), null, null, clock.instant()));
        assertThat(job.sendOnce()).isEqualTo(1);
        assertThat(sender.calls).hasSize(2);
    }

    @Test
    void 모르는_종류나_대상의_알림은_SKIPPED로_끝내고_나머지는_보낸다() {
        Member me = member("ExponentPushToken[a]");
        for (int i = 0; i < 3; i++) {
            notify(me.id(), new Fixtures(jdbc, tx).club("크루" + i, me.id()));
        }
        List<Long> ids = jdbc.queryForList("SELECT id FROM notifications ORDER BY id", Long.class);
        jdbc.update("UPDATE notifications SET type = 'FROM_NEWER_SERVER' WHERE id = ?", ids.get(0));
        jdbc.update("UPDATE notifications SET target_type = 'NEW_TARGET' WHERE id = ?", ids.get(1));

        assertThat(job.sendOnce()).isEqualTo(3);

        assertThat(pushStatus()).containsExactly("SKIPPED", "SKIPPED", "SENT");
        assertThat(sender.calls).singleElement().satisfies(call -> assertThat(call).hasSize(1));
        assertThat(job.sendOnce()).isZero();
    }

    @Test
    void 로그아웃한_세션의_기기로는_보내지_않는다() {
        Member me = member("ExponentPushToken[out]");
        jdbc.update("UPDATE login_sessions SET revoked_at = now(), revoke_reason = 'LOGOUT'");
        notify(me.id(), new Fixtures(jdbc, tx).club("크루", me.id()));

        job.sendOnce();

        assertThat(pushStatus()).containsExactly("SKIPPED");
        assertThat(sender.calls).isEmpty();
    }

    @Test
    void 기기가_없어진_토큰은_지우고_다른_기기로_받았으면_SENT() {
        Member me = member("ExponentPushToken[old]");
        TestTokens.Login second = testTokens.again(me.login(), ClientType.APP);
        device(second, "ExponentPushToken[new]");
        notify(me.id(), new Fixtures(jdbc, tx).club("크루", me.id()));
        sender.answer(messages -> new PushResult.Accepted(messages.stream()
                .map(m -> m.token().contains("old") ? PushResult.Ticket.DEVICE_NOT_REGISTERED : PushResult.Ticket.OK)
                .toList()));

        job.sendOnce();

        assertThat(pushStatus()).containsExactly("SENT");
        assertThat(jdbc.queryForList("SELECT token FROM push_devices", String.class))
                .containsExactly("ExponentPushToken[new]");
    }

    @Test
    void 모든_기기가_오류면_FAILED() {
        Member me = member("ExponentPushToken[x]");
        notify(me.id(), new Fixtures(jdbc, tx).club("크루", me.id()));
        sender.answer(messages -> new PushResult.Accepted(
                messages.stream().map(m -> PushResult.Ticket.ERROR).toList()));

        job.sendOnce();

        assertThat(pushStatus()).containsExactly("FAILED");
    }

    @Test
    void 받지_않은_게_확실하면_WAITING으로_두고_다음_실행에_다시_보낸다() {
        Member me = member("ExponentPushToken[x]");
        notify(me.id(), new Fixtures(jdbc, tx).club("크루", me.id()));
        sender.answer(messages -> new PushResult.NotAccepted("Expo 503"));

        assertThat(job.sendOnce()).isZero();
        assertThat(pushStatus()).containsExactly("WAITING");

        sender.answer(FakePushSender::allOk);
        job.sendOnce();
        assertThat(pushStatus()).containsExactly("SENT");
        assertThat(sender.calls).hasSize(2);
    }

    @Test
    void 받았는지_모르면_FAILED로_끝내_다시_보내지_않는다() {
        Member me = member("ExponentPushToken[x]");
        notify(me.id(), new Fixtures(jdbc, tx).club("크루", me.id()));
        sender.answer(messages -> new PushResult.Failed("응답 없음"));

        job.sendOnce();
        job.sendOnce();

        assertThat(pushStatus()).containsExactly("FAILED");
        assertThat(sender.calls).hasSize(1);
    }

    @Test
    void 한_번_실행은_백_개_묶음_하나이고_묶음마다_결과가_남는다() {
        Member me = member("ExponentPushToken[x]");
        long club = new Fixtures(jdbc, tx).club("크루", me.id());
        tx.executeWithoutResult(s -> {
            for (int i = 0; i < PushSendJob.CHUNK + 5; i++) {
                writer.write(List.of(me.id()), NotificationType.CLUB_APPROVED, NotificationTarget.club(club), me.id(),
                        null, Instant.ofEpochSecond(i));
            }
        });

        assertThat(job.sendOnce()).isEqualTo(PushSendJob.CHUNK);
        assertThat(count("notifications WHERE push_status = 'WAITING'")).isEqualTo(5);
        assertThat(sender.calls).singleElement().satisfies(call -> assertThat(call).hasSize(PushSendJob.CHUNK));
    }

    @Test
    void 실행_기록은_처리한_건이_있을_때만_남는다() {
        job.run();
        assertThat(count("batch_runs")).isZero();

        Member me = member("ExponentPushToken[x]");
        notify(me.id(), new Fixtures(jdbc, tx).club("크루", me.id()));
        job.run();
        assertThat(jdbc.queryForMap("SELECT job, processed, result FROM batch_runs"))
                .containsEntry("job", PushSendJob.JOB).containsEntry("processed", 1).containsEntry("result", "SUCCESS");
    }

    // ── 도우미 ──

    private record Member(long id, TestTokens.Login login) {
    }

    @Test
    void 전원_공지보다_다른_알림을_먼저_보내고_내린_공지는_보내지_않는다() {
        for (int i = 0; i < PushSendJob.CHUNK; i++) {
            member("ExponentPushToken[m" + i + "]");
        }
        long someone = jdbc.queryForObject("SELECT min(id) FROM users", Long.class);
        long notice = notice(someone, "점검 안내");
        notify(someone, new Fixtures(jdbc, tx).club("크루", someone));

        job.sendOnce();

        assertThat(sender.calls).singleElement().satisfies(call -> {
            assertThat(call).hasSize(PushSendJob.CHUNK);
            assertThat(call.getFirst().body()).isEqualTo("가입이 승인됐어요");
            assertThat(call.get(1).body()).isEqualTo("공지: 점검 안내");
            assertThat(((Map<?, ?>) call.get(1).data().get("target")).get("noticeId")).isNotNull();
        });

        jdbc.update("UPDATE service_notices SET removed_at = now(), removed_by_user_id = ? WHERE id = ?", someone, notice);
        job.sendOnce();
        assertThat(sender.calls).hasSize(1);
        assertThat(count("notifications WHERE push_status = 'SKIPPED'")).isEqualTo(1);
    }

    private long notice(long writer, String title) {
        long id = jdbc.queryForObject("""
                INSERT INTO service_notices (title, body, important, written_by_user_id, published_at)
                VALUES (?, '본문', true, ?, now()) RETURNING id""", Long.class, title, writer);
        tx.executeWithoutResult(s -> this.writer.writeToAllActive(NotificationType.SERVICE_NOTICE,
                NotificationTarget.serviceNotice(id), clock.instant()));
        return id;
    }

    private Member member(String token) {
        TestTokens.Login login = testTokens.login(UserStatus.ACTIVE, ClientType.APP);
        device(login, token);
        return new Member(userId(login), login);
    }

    private void device(TestTokens.Login login, String token) {
        jdbc.update("""
                INSERT INTO push_devices (session_id, token, platform)
                SELECT id, ?, 'IOS' FROM login_sessions WHERE public_id = ?""", token, login.sessionPublicId());
    }

    private void notify(long user, long club) {
        tx.executeWithoutResult(s -> writer.write(List.of(user), NotificationType.CLUB_APPROVED,
                NotificationTarget.club(club), user, null, clock.instant()));
    }

    private List<String> pushStatus() {
        return jdbc.queryForList("SELECT push_status FROM notifications ORDER BY id", String.class);
    }

    private long count(String fromWhere) {
        return jdbc.queryForObject("SELECT count(*) FROM " + fromWhere, Long.class);
    }

    private long userId(TestTokens.Login login) {
        return jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, login.userPublicId());
    }
}
