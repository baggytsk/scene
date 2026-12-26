package scene.reservation;

import java.util.List;

/** 물품 예약 여러 건: 예약 승인 권한자가 처리할 것(시작 순) 또는 끝난 내 대여(늦게 끝난 순) */
public record ItemReservationList(List<ItemReservationView> items) {
}
