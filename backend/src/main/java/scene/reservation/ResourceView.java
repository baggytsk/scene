package scene.reservation;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** 연습 공간 하나와 사용 규칙 (FN-3) */
public record ResourceView(UUID resourceId, String name, @Nullable String notice, @Nullable Integer capacity,
        ApprovalMode approvalMode, int bookingWindowDays, @Nullable Integer maxHours, boolean returnRecordEnabled) {

    static ResourceView of(ReservationStore.ResourceRow r) {
        return new ResourceView(r.publicId(), r.name(), r.notice(), r.capacity(), r.approvalMode(),
                r.bookingWindowDays(), r.maxHours(), r.returnRecordEnabled());
    }
}
