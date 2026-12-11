package scene.reservation;

import java.util.List;
import java.util.UUID;

/** 내 다가오는 일정: 내가 담당자 · 함께하는 사람인 확정 예약 중 끝나지 않은 것, 시작 순 */
public record UpcomingReservations(List<UpcomingReservation> items) {

    public record UpcomingReservation(ReservationView reservation, UpcomingClub club, String resourceName) {
    }

    public record UpcomingClub(UUID clubId, String name) {
    }
}
