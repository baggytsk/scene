package scene.reservation;

import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** 빌릴 수 있는 물품 하나 (FN-4). {@code current}는 지금 빌려 간 사람, 없으면 비어 있다 */
public record ItemView(UUID itemId, String name, @Nullable String notice, ApprovalMode approvalMode,
        @Nullable String storagePlace, @Nullable String pickupPlace,
        @Nullable CurrentLoan current) {

    /** 아직 반납하지 않은 대여. 여럿이면 가장 먼저 빌린 것 */
    public record CurrentLoan(ReservationView.ReservationOwner borrower, LocalDate returnsOn, boolean overdue) {
    }
}
