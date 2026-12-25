package scene.reservation;

import java.util.List;

/** 물품 하나와 아직 끝나지 않은 예약 (날짜를 고를 때 쓴다), 시작 순 */
public record ItemDetail(ItemView item, List<ItemReservationView> reservations) {
}
