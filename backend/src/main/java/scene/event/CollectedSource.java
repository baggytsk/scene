package scene.event;

import java.time.Instant;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;
import scene.common.time.SceneTime;

/**
 * 서비스가 공개된 게시물을 보고 정리한 행사의 칸 (회원이 올린 행사에는 없다).
 *
 * @param checkedOn 원본을 마지막으로 확인한 날
 * @param priceNote '유료 · 무료' 대신 보일 글
 * @param details   시트에만 있는 칸 (파일로 넣은 행사에는 없다)
 */
public record CollectedSource(String hostName, LocalDate checkedOn, @Nullable String priceNote, TimeKnown timeKnown,
        @Nullable CollectedDetails details) {

    CollectedSource checkedOn(LocalDate day) {
        return new CollectedSource(hostName, day, priceNote, timeKnown, details);
    }

    CollectedSource details(@Nullable CollectedDetails value) {
        return new CollectedSource(hostName, checkedOn, priceNote, timeKnown, value);
    }

    /** 모르는 시각을 채운다 (서울 0시) */
    EventFields fill(EventFields f) {
        if (timeKnown == TimeKnown.FULL) {
            return f;
        }
        LocalDate day = SceneTime.date(f.startsAt());
        Instant start = timeKnown == TimeKnown.DATE_ONLY ? SceneTime.startOf(day) : f.startsAt();
        return new EventFields(start, SceneTime.startOf(day.plusDays(1)), f.region(), f.placeName(), f.address(),
                f.applyMethod(), f.onsiteAlso(), f.externalUrl());
    }
}
