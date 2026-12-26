package scene.reservation;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 정기 예약 한 건. 요일은 1(월) ~ 7(일), 시각은 서울 기준 정시(끝 24는 다음 날 0시).
 * {@code skippedDates}는 이번 요청에서 겹쳐서 건너뛴 날 (목록 조회는 빈 목록)
 * {@code participants}는 새 회차마다 들어가는 함께 쓰는 부원 (한 회차에서 빠진 사람도 여기에는 남는다)
 */
public record RecurringReservationView(UUID recurrenceId, UUID resourceId, String resourceName, String name,
        int weekday, int startHour, int endHour, LocalDate startsOn, LocalDate endsOn,
        ReservationView.ReservationOwner owner, List<LocalDate> skippedDates,
        List<ReservationView.ReservationOwner> participants) {

    RecurringReservationView withParticipants(List<ReservationView.ReservationOwner> people) {
        return new RecurringReservationView(recurrenceId, resourceId, resourceName, name, weekday, startHour, endHour,
                startsOn, endsOn, owner, skippedDates, List.copyOf(people));
    }
}
