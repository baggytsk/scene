package scene.common.time;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * 서비스 기준 시간대 (ADR-009). 저장은 UTC이고, 칸 경계 · 날짜 · 요일처럼 사람이 보는 시각의 계산만 서울 기준이다.
 */
public final class SceneTime {

    public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    private SceneTime() {
    }

    /** 서울 기준 정시(분 · 초 0)인가 */
    public static boolean onHour(Instant instant) {
        ZonedDateTime local = instant.atZone(ZONE);
        return local.getMinute() == 0 && local.getSecond() == 0 && local.getNano() == 0;
    }

    public static LocalDate date(Instant instant) {
        return instant.atZone(ZONE).toLocalDate();
    }

    /** 그 날짜의 서울 0시 */
    public static Instant startOf(LocalDate date) {
        return date.atStartOfDay(ZONE).toInstant();
    }
}
