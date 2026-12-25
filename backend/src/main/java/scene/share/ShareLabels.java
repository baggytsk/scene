package scene.share;

import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
 * 공유 페이지의 화면 이름 · 날짜 모양. 앱의 이름표(app/src/club/codes.ts · app/src/event/codes.ts)와 같은 글자를 쓴다.
 * 공유 페이지만 서버가 그리므로 서버에 둔다
 */
final class ShareLabels {

    private static final Map<Region, String> REGIONS = Map.ofEntries(Map.entry(Region.SEOUL, "서울"),
            Map.entry(Region.BUSAN, "부산"), Map.entry(Region.DAEGU, "대구"), Map.entry(Region.INCHEON, "인천"),
            Map.entry(Region.GWANGJU, "광주"), Map.entry(Region.DAEJEON, "대전"), Map.entry(Region.ULSAN, "울산"),
            Map.entry(Region.SEJONG, "세종"), Map.entry(Region.GYEONGGI, "경기"), Map.entry(Region.GANGWON, "강원"),
            Map.entry(Region.CHUNGBUK, "충북"), Map.entry(Region.CHUNGNAM, "충남"), Map.entry(Region.JEONBUK, "전북"),
            Map.entry(Region.JEONNAM, "전남"), Map.entry(Region.GYEONGBUK, "경북"), Map.entry(Region.GYEONGNAM, "경남"),
            Map.entry(Region.JEJU, "제주"));

    private static final Map<Genre, String> GENRES = Map.ofEntries(Map.entry(Genre.HIPHOP, "힙합"),
            Map.entry(Genre.BREAKING, "브레이킹"), Map.entry(Genre.LOCKING, "락킹"),
            Map.entry(Genre.WAACKING, "왁킹"), Map.entry(Genre.HOUSE, "하우스"),
            Map.entry(Genre.POPPING, "팝핑"), Map.entry(Genre.KRUMP, "크럼프"),
            Map.entry(Genre.VOGUING, "보깅"), Map.entry(Genre.CHOREOGRAPHY, "코레오그래피"),
            Map.entry(Genre.GIRLS_HIPHOP, "걸스힙합"), Map.entry(Genre.DANCEHALL, "댄스홀"),
            Map.entry(Genre.SOUL, "소울"), Map.entry(Genre.TUTTING, "텃팅"),
            Map.entry(Genre.AFRO, "아프로"), Map.entry(Genre.ALL, "올장르"));

    private static final Map<EventKind, String> KINDS = Map.of(EventKind.BATTLE, "배틀", EventKind.COMPETITION, "경연",
            EventKind.SHOWCASE, "쇼케이스", EventKind.REGULAR_SHOW, "정기공연", EventKind.PARTY, "파티",
            EventKind.MEETUP, "세션", EventKind.CLASS, "클래스", EventKind.WORKSHOP, "워크샵");

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M.d E", Locale.KOREAN);
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("M.d HH:mm", Locale.KOREAN);

    private ShareLabels() {
    }

    static String region(Region region) {
        return REGIONS.get(region);
    }

    static String genre(Genre genre) {
        return GENRES.get(genre);
    }

    static String kinds(List<EventKind> kinds) {
        return String.join(" · ", kinds.stream().map(KINDS::get).toList());
    }

    static String type(ClubType type) {
        return type == ClubType.CLUB ? "동아리" : "크루";
    }

    /** {@code 12.19 토 오후 2시} · {@code 12.19 토 오후 2시 30분} (서울 기준) */
    static String startsAt(Instant instant) {
        ZonedDateTime t = instant.atZone(SceneTime.ZONE);
        int hour = t.getHour() % 12 == 0 ? 12 : t.getHour() % 12;
        String time = (t.getHour() < 12 ? "오전 " : "오후 ") + hour + "시"
                + (t.getMinute() == 0 ? "" : " " + t.getMinute() + "분");
        return DAY.format(t) + " " + time;
    }

    /** 모은 행사는 시각을 모를 수 있고, 매주 하는 수업은 요일을 함께 적는다: {@code 1.9 토, 시간 미정} · {@code 1.4 월 오후 3시부터} */
    static String startsAt(EventDetail e) {
        boolean dayOnly = e.source() != null && e.source().timeKnown() == TimeKnown.DATE_ONLY;
        if (e.weekly() != null) {
            String days = e.weekly().days().stream().map(d -> d.getDisplayName(TextStyle.SHORT, Locale.KOREAN))
                    .collect(Collectors.joining(", "));
            String first = startsAt(e.startsAt());
            String time = first.substring(day(e.startsAt()).length() + 1);
            return "매주 " + days + (dayOnly ? "" : " " + time) + ", " + day(e.startsAt()) + "부터" + (dayOnly ? ", 시간 미정" : "");
        }
        return (dayOnly ? day(e.startsAt()) : startsAt(e.startsAt())) + (EventKind.ongoing(e.kinds()) ? "부터" : "")
                + (dayOnly ? ", 시간 미정" : "");
    }

    /** {@code 1.10 토} (서울 기준) */
    static String day(Instant instant) {
        return DAY.format(instant.atZone(SceneTime.ZONE));
    }

    /** {@code 12.18 23:59} (서울 기준) */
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
