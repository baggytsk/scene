package scene.user;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import scene.common.time.SceneTime;

/** 탈퇴 유예 기간 */
public final class WithdrawalPeriod {

    /** 이 안에 다시 로그인하면 취소를 고를 수 있다 */
    public static final Duration GRACE = Duration.ofDays(30);

    /** 아직 소유자인 회원: 끝나기 7일 전부터 날마다 서비스 관리자에게 다시 알린다 */
    public static final Duration REMIND_OWNER_AFTER = GRACE.minusDays(7);

    /** 카카오 연결 끊기가 계속 실패해도 신청 뒤 이만큼 지나면 끊기 없이 완료 (파기가 끝없이 밀리지 않게) */
    public static final Duration UNLINK_GIVE_UP = GRACE.plusDays(3);

    /** 완료 작업이 도는 시각 (서울). {@code WithdrawalCompletionJob}의 cron과 같다 */
    public static final LocalTime RUNS_AT = LocalTime.of(4, 50);

    private WithdrawalPeriod() {
    }

    /** 실제로 지워지는 때: 30일이 지난 뒤 처음 도는 완료 작업 */
    public static Instant completesAt(Instant requestedAt) {
        ZonedDateTime due = requestedAt.plus(GRACE).atZone(SceneTime.ZONE);
        ZonedDateTime run = due.with(RUNS_AT);
        return (run.isBefore(due) ? run.plusDays(1) : run).toInstant();
    }
}
