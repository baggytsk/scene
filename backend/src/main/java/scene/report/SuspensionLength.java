package scene.report;

import java.time.Duration;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** 이용 정지 기간 */
public enum SuspensionLength {
    DAYS_7(Duration.ofDays(7)),
    DAYS_30(Duration.ofDays(30)),
    PERMANENT(null);

    private final @Nullable Duration length;

    SuspensionLength(@Nullable Duration length) {
        this.length = length;
    }

    /** 끝나는 때. 영구면 비움 */
    @Nullable Instant endsAt(Instant from) {
        return length == null ? null : from.plus(length);
    }
}
