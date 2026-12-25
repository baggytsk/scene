package scene.reservation;

import java.util.List;

/** 예약 승인 권한자가 볼 것: 승인 대기 · 대여 중 · 반납 늦음, 시작 순 */
public record ItemReservationList(List<ItemReservationView> items) {
}
