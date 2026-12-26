package scene.club;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.DayOfWeek;

/** 정기 연습 시간 (소개에만 보인다). {@code HH:mm}, 10분 단위. 끝이 시작보다 이르면 다음 날 */
public record PracticeTime(@NotNull DayOfWeek day, @NotNull @Pattern(regexp = TIME) String startsAt,
        @NotNull @Pattern(regexp = TIME) String endsAt) {

    private static final String TIME = "([01]\\d|2[0-3]):[0-5]0";
}
