package scene.reservation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** 예약을 찾아보는 화면들의 응답 (내 예약 · 최근 처리 · 오늘 전체 · 빈 시간 · 최근 함께한 부원) */
public final class ReservationBrowse {

    private ReservationBrowse() {
    }

    /** 내 예약의 탭. {@code UPCOMING}은 끝나지 않은 확정 + 시작 전 대기, {@code ENDED}는 거절 · 취소 */
    public enum MineType {
        UPCOMING, PAST, ENDED
    }

    public record ReservationRecords(List<ReservationRecord> items) {
    }

    /**
     * 공간 이름을 붙인 예약 한 건.
     *
     * @param resourceDeleted 지운 공간 (다시 신청할 수 없다)
     * @param decidedAt       확정 · 거절 · 취소한 시각
     */
    public record ReservationRecord(ReservationView reservation, String resourceName, boolean resourceDeleted,
            @Nullable Instant decidedAt) {
    }

    /** 오늘(서울) 걸친 확정 예약, 시작 순. 대기 · 차단 · 함께 쓰는 사람은 싣지 않는다 */
    public record TodayReservations(List<TodayReservation> items) {
    }

    public record TodayReservation(UUID reservationId, UUID resourceId, String resourceName, Instant startsAt,
            Instant endsAt, @Nullable String title, @Nullable String ownerNickname) {
    }

    /** 찬 시간 대신 권하는 시간. 같은 공간이 먼저, 최대 4개 */
    public record FreeSlots(List<FreeSlot> items) {
    }

    public record FreeSlot(UUID resourceId, String resourceName, Instant startsAt, Instant endsAt) {
    }

    /** 최근 순. 회원 번호만 주고, 이름은 앱이 가진 부원 목록에서 찾는다 */
    public record RecentPartners(List<UUID> userIds) {
    }
}
