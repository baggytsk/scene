package scene.reservation;

/** 예약 상태. 거절 · 취소는 끝 상태다 (되살리지 않는다) */
public enum ReservationStatus {
    PENDING, CONFIRMED, REJECTED, CANCELED
}
