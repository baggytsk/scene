package scene.reservation;

import java.util.List;

/** 예약 목록 (승인 대기 등), 시작 순 */
public record ReservationList(List<ReservationView> items) {
}
