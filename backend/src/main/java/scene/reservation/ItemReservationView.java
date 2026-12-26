package scene.reservation;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * 물품 예약 한 건. 날짜는 서울 기준이고 {@code returnsOn}은 그날까지 쓴다.
 *
 * @param memo 사용 목적. 빌린 사람 본인 · 예약 승인 권한자에게만 준다
 * @param rejectReason 거절 사유. 전달했으면 빌린 사람 본인에게, 예약 승인 권한자에게는 늘 (90일)
 */
public record ItemReservationView(UUID reservationId, UUID itemId, String itemName, LoanState state,
        LocalDate startsOn, LocalDate returnsOn, @Nullable String memo,
        ReservationView.@Nullable ReservationOwner borrower, @Nullable EndReason endReason,
        @Nullable Instant returnedAt, boolean mine, @Nullable String rejectReason) {

    /** 저장하지 않고 예약 상태와 지금 시각으로 정한다 */
    public enum LoanState {
        PENDING, RESERVED,
        /** 대여 중 */
        OUT,
        OVERDUE, RETURNED, REJECTED, CANCELED;

        static LoanState of(ReservationStatus status, Instant startsAt, Instant endsAt, Instant now) {
            return switch (status) {
                // 일괄 처리 전이라도 시작일이 끝난 대기는 거절로 본다
                case PENDING -> startsAt.isAfter(ResourceKind.ITEM.openAfter(now)) ? PENDING : REJECTED;
                case CONFIRMED -> startsAt.isAfter(now) ? RESERVED : endsAt.isAfter(now) ? OUT : OVERDUE;
                case REJECTED -> REJECTED;
                case CANCELED -> CANCELED;
                case RETURNED -> RETURNED;
            };
        }
    }
}
