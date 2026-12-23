package scene.reservation;

import java.util.List;

/** 예약 승인 권한자의 사용 후 기록 목록, 늦게 끝난 순 */
public record ReturnList(List<ReturnItem> items) {

    public record ReturnItem(ReservationView reservation, String resourceName, ReturnState state) {
    }

    public enum ReturnState {
        /** 아직 기록 없음 */
        MISSING,
        /** 확인 전 */
        WRITTEN,
        CONFIRMED
    }
}
