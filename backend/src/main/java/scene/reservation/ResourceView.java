package scene.reservation;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * 연습 공간 하나와 사용 규칙 (FN-3).
 *
 * @param noticeConsentRequired 예약 전에 주의사항 동의를 받는다 (예약 승인 권한자는 빼고)
 * @param noticeHash            동의를 받을 때만. 예약할 때 동의한 글로 돌려보낸다
 * @param openHour              예약 가능 시간의 시작(서울 0~23). {@code closeHour}(1~24)가 더 이르면 다음 날까지. 0 ~ 24는 제한 없음
 * @param bookingOpenWeekday 비어 있으면 매일 하루씩, 있으면 그 요일(1 월 ~ 7 일) 0시(서울)에 예약 기간만큼 한 번에 열린다
 * @param bookableUntil 지금 예약할 수 있는 마지막 날(서울). 예약 승인 권한자는 이 날과 관계없다. 언제나 있지만, 되돌린 서버에는 없어 선택으로 둔다
 * @param maintenance           점검 중이면 까닭과 기간
 */
public record ResourceView(UUID resourceId, String name, @Nullable String notice, @Nullable Integer capacity,
        ApprovalMode approvalMode, int bookingWindowDays, @Nullable Integer maxHours, boolean returnRecordEnabled,
        boolean noticeConsentRequired, @Nullable String noticeHash, int openHour, int closeHour,
        @Nullable Integer bookingOpenWeekday, @Nullable LocalDate bookableUntil, @Nullable Maintenance maintenance) {

    /** 점검. {@code endsOn}(서울 날짜) 24시까지 */
    public record Maintenance(String reason, Instant startsAt, LocalDate endsOn) {
    }

    static ResourceView of(ReservationStore.ResourceRow r, LocalDate today, @Nullable Maintenance maintenance) {
        return new ResourceView(r.publicId(), r.name(), r.notice(), r.capacity(), r.approvalMode(),
                r.bookingWindowDays(), r.maxHours(), r.returnRecordEnabled(), r.noticeHash() != null, r.noticeHash(),
                r.openHour(), r.closeHour(), r.bookingOpenWeekday(), r.bookableUntil(today), maintenance);
    }
}
