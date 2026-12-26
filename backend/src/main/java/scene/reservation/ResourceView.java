package scene.reservation;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * 연습 공간 하나와 사용 규칙 (FN-3).
 *
 * @param noticeConsentRequired 예약 전에 주의사항 동의를 받는다 (예약 승인 권한자는 빼고)
 * @param noticeHash            동의를 받을 때만. 예약할 때 동의한 글로 돌려보낸다
 */
public record ResourceView(UUID resourceId, String name, @Nullable String notice, @Nullable Integer capacity,
        ApprovalMode approvalMode, int bookingWindowDays, @Nullable Integer maxHours, boolean returnRecordEnabled,
        boolean noticeConsentRequired, @Nullable String noticeHash) {

    static ResourceView of(ReservationStore.ResourceRow r) {
        return new ResourceView(r.publicId(), r.name(), r.notice(), r.capacity(), r.approvalMode(),
                r.bookingWindowDays(), r.maxHours(), r.returnRecordEnabled(), r.noticeHash() != null, r.noticeHash());
    }
}
