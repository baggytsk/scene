package scene.reservation;

import java.util.List;

/** 한 공간의 시간표: 기간과 겹치는 확정(예약 · 차단)과 시작 전 대기, 시작 순 */
public record Timetable(List<ReservationView> items) {
}
