package scene.reservation;

/** 예약 한 건 + 공간 이름 (지운 공간이어도 이름이 나온다) */
public record ReservationDetail(ReservationView reservation, String resourceName) {
}
