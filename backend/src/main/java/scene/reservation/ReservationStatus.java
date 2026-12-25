package scene.reservation;

/** 예약 상태. 거절 · 취소 · 반납은 끝 상태다 (되살리지 않는다). 반납은 물품만 */
public enum ReservationStatus {
    PENDING, CONFIRMED, REJECTED, CANCELED, RETURNED
}
