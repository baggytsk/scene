package scene.event;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import scene.common.code.Genre;

/** 만들기 · 고치기 본문 (통째로). 형태는 하나 이상, 정해진 순서로. 글자는 컨트롤러 요청에서 정규화 · 길이 검사를 마쳤다 */
public record EventInput(List<EventKind> kinds, String title, EventFields fields, boolean paid, List<Genre> genres,
        List<UUID> posterIds, @Nullable String description, @Nullable String eligibility, @Nullable String notes,
        @Nullable String instagramUrl, @Nullable String lineup, @Nullable Instant externalClosesAt,
        @Nullable WeeklyClass weekly, @Nullable CollectedSource source) {

    public EventInput {
        kinds = kinds.stream().distinct().sorted().toList();
        genres = List.copyOf(genres);
        posterIds = List.copyOf(posterIds);
    }

    /** 모은 행사로 (모르는 시각도 채운다) */
    EventInput collected(CollectedSource by) {
        return new EventInput(kinds, title, by.fill(fields), paid, genres, posterIds, description, eligibility, notes,
                instagramUrl, lineup, externalClosesAt, weekly, by);
    }

    EventInput notes(@Nullable String value) {
        return new EventInput(kinds, title, fields, paid, genres, posterIds, description, eligibility, value,
                instagramUrl, lineup, externalClosesAt, weekly, source);
    }

    EventInput with(EventFields otherFields, @Nullable Instant otherClosesAt) {
        return new EventInput(kinds, title, otherFields, paid, genres, posterIds, description, eligibility, notes,
                instagramUrl, lineup, otherClosesAt, weekly, source);
    }

    /** 마지막 수업 · 행사가 끝나는 때 */
    Instant lastEndsAt() {
        return WeeklyClass.lastEnd(fields, weekly);
    }

    /** 같은 내용인가. 장르는 순서를 보지 않고, 포스터는 순서까지 본다 */
    boolean sameAs(EventInput other) {
        return kinds.equals(other.kinds) && title.equals(other.title) && fields.equals(other.fields) && paid == other.paid
                && new HashSet<>(genres).equals(new HashSet<>(other.genres)) && posterIds.equals(other.posterIds)
                && java.util.Objects.equals(description, other.description)
                && java.util.Objects.equals(eligibility, other.eligibility)
                && java.util.Objects.equals(notes, other.notes)
                && java.util.Objects.equals(instagramUrl, other.instagramUrl)
                && java.util.Objects.equals(lineup, other.lineup)
                && java.util.Objects.equals(externalClosesAt, other.externalClosesAt)
                && java.util.Objects.equals(weekly, other.weekly)
                && java.util.Objects.equals(source, other.source);
    }
}
