package scene.reservation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** 사용 후 기록. 담당자 본인과 예약 승인 권한자에게만 나간다. {@code confirmedAt}이 있으면 확인된 기록 */
public record ReturnRecord(@Nullable String message, List<ReturnPhoto> photos, Instant createdAt,
        @Nullable Instant confirmedAt) {

    /** 올린 순서. 주소는 최대 12분 뒤 만료된다 (예약을 다시 받으면 새 주소) */
    public record ReturnPhoto(UUID photoId, String url, String thumbnailUrl) {
    }
}
