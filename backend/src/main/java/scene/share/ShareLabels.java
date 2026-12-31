package scene.share;

import java.text.NumberFormat;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import scene.club.ClubType;
import scene.common.code.Genre;
import scene.common.code.Region;
import scene.common.time.SceneTime;
import scene.event.EventDetail;
import scene.event.EventKind;
import scene.event.TimeKnown;

/**
 * 공유 페이지의 글자 · 날짜 모양. 공유 페이지만 서버가 그리므로 서버에 둔다
 */
final class ShareLabels {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M월 d일 EEEE", Locale.KOREAN);
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("M월 d일 EEEE HH:mm", Locale.KOREAN);

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.KOREAN);

    private ShareLabels() {
    }

    static String region(Region region) {
        return region.label();
    }

    static String genre(Genre genre) {
        return genre.label();
    }

    static String kinds(List<EventKind> kinds) {
        return String.join(", ", kinds.stream().map(EventKind::label).toList());
    }

    static String type(ClubType type) {
        return type == ClubType.CLUB ? "동아리" : "크루";
    }

    /** 모은 행사는 시각을 모를 수 있고, 매주 하는 수업은 요일을 함께 적는다: {@code 1월 9일 토요일, 시간 미정} · {@code 1월 4일 월요일 15:00부터} */
    static String startsAt(EventDetail e) {
        boolean dayOnly = e.source() != null && e.source().timeKnown() == TimeKnown.DATE_ONLY;
        if (e.weekly() != null) {
            String days = e.weekly().days().stream().map(d -> d.getDisplayName(TextStyle.SHORT, Locale.KOREAN))
                    .collect(Collectors.joining(", "));
            return "매주 " + days + (dayOnly ? "" : " " + TIME.format(e.startsAt().atZone(SceneTime.ZONE))) + ", " + day(e.startsAt()) + "부터" + (dayOnly ? ", 시간 미정" : "");
        }
        return (dayOnly ? day(e.startsAt()) : dayTime(e.startsAt())) + (EventKind.ongoing(e.kinds()) ? "부터" : "")
                + (dayOnly ? ", 시간 미정" : "");
    }

    /** {@code 1월 10일 토요일} (서울 기준) */
    static String day(Instant instant) {
        return DAY.format(instant.atZone(SceneTime.ZONE));
    }

    /** {@code 12월 18일 금요일 23:59} (서울 기준) */
    static String dayTime(Instant instant) {
        return DAY_TIME.format(instant.atZone(SceneTime.ZONE));
    }

    static String won(int price) {
        return price == 0 ? "무료" : NumberFormat.getIntegerInstance(Locale.KOREA).format(price) + "원";
    }

    /** 코드 포인트로 자른다 (이모지가 반으로 갈리지 않게). 잘랐으면 끝에 … */
    static @Nullable String cut(@Nullable String text, int max) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String trimmed = text.strip();
        if (trimmed.codePointCount(0, trimmed.length()) <= max) {
            return trimmed;
        }
        return trimmed.substring(0, trimmed.offsetByCodePoints(0, max)).stripTrailing() + "…";
    }
}
