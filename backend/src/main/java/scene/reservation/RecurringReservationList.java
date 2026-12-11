package scene.reservation;

import java.util.List;

/** 끝나지 않은 정기 예약 (공간 · 요일 · 시작 순) */
public record RecurringReservationList(List<RecurringReservationView> items) {
}
