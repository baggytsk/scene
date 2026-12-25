package scene.event;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import scene.common.time.SceneTime;

/**
 * 매주 하는 수업. 행사의 일시는 첫 수업이다.
 *
 * @param days  요일 하나 이상 (월요일부터)
 * @param until 마지막 수업일 (모르면 비움: 첫 수업부터 12주로 본다)
 */
public record WeeklyClass(@NotNull @Size(min = 1, max = 7) List<@NotNull DayOfWeek> days, @Nullable LocalDate until) {

    private static final int UNKNOWN_DAYS = 84;

    public WeeklyClass {
        days = days == null ? List.of() : days.stream().distinct().sorted().toList();
    }

    /** 마지막 수업이 끝나는 때. DB의 last_ends_at과 같은 식 (V31) */
    static Instant lastEnd(EventFields f, @Nullable WeeklyClass weekly) {
        if (weekly == null) {
            return f.endsAt();
        }
        LocalDate first = SceneTime.date(f.startsAt());
        LocalDate last = weekly.until() == null ? first.plusDays(UNKNOWN_DAYS) : weekly.until();
        Instant end = SceneTime.startOf(last).plus(Duration.between(SceneTime.startOf(first), f.endsAt()));
        return end.isAfter(f.endsAt()) ? end : f.endsAt();
    }

    static @Nullable WeeklyClass read(ResultSet rs) throws SQLException {
        Array days = rs.getArray("weekly_days");
        return days == null ? null : new WeeklyClass(
                Arrays.stream((String[]) days.getArray()).map(DayOfWeek::valueOf).toList(),
                rs.getObject("weekly_until", LocalDate.class));
    }

    /** 'MONDAY,THURSDAY' */
    @JsonIgnore
    String codes() {
        return days.stream().map(Enum::name).collect(Collectors.joining(","));
    }
}
