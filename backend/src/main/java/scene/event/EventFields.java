package scene.event;

import java.time.Instant;
import org.jspecify.annotations.Nullable;
import scene.common.code.Region;

/**
 * 검수 대상 8칸: 일시 · 장소 · 신청 방식 · 외부 링크 (FN-9).
 * 승인된 행사에서는 수정본 승인으로만 바뀐다. 글자는 정규화를 마친 값이다
 */
public record EventFields(Instant startsAt, Instant endsAt, Region region, String placeName, String address,
        ApplyMethod applyMethod, boolean onsiteAlso, @Nullable String externalUrl) {
}
