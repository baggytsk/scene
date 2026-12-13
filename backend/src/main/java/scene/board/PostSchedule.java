package scene.board;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * 공지 일정. 끝은 반열린(그 시각은 빼고).
 * 종일이면 {@code startsAt} · {@code endsAt} 모두 서울 0시이고, {@code endsAt}은 마지막 날 다음 날 0시다
 * (12/20~12/22 = 12/20 00:00+09:00 ~ 12/23 00:00+09:00).
 */
public record PostSchedule(boolean allDay, Instant startsAt, @Nullable Instant endsAt, @Nullable String place) {
}
