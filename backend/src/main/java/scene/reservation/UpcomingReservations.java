package scene.reservation;

import java.util.List;
import java.util.UUID;

/**
 * 내 다가오는 일정: 내가 담당자 · 함께하는 사람인 끝나지 않은 확정과 시작 전 대기, 시작 순.
 *
 * @param returnsToWrite 끝났고 지금 사용 후 기록을 남길 수 있는데 아직 없는 내 예약 (담당자만), 늦게 끝난 순
 */
public record UpcomingReservations(List<UpcomingReservation> items, List<UpcomingReservation> returnsToWrite) {

    public record UpcomingReservation(ReservationView reservation, UpcomingClub club, String resourceName) {
    }

    public record UpcomingClub(UUID clubId, String name) {
    }
}
