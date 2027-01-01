package scene.event;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import scene.common.code.Genre;
import scene.common.code.Region;
import scene.common.time.SceneTime;

/** 행사 시트의 한 행을 행사 칸으로 바꾼다. 시트의 글자 모양은 여기만 안다. 시트가 기준이라 글은 고치지 않고 옮긴다 */
final class SheetEventConverter {

    static final Map<String, EventKind> KINDS = Map.of("배틀", EventKind.BATTLE, "경연", EventKind.COMPETITION,
            "쇼케이스", EventKind.SHOWCASE, "정기공연", EventKind.REGULAR_SHOW, "파티", EventKind.PARTY,
            "세션", EventKind.MEETUP, "클래스", EventKind.CLASS, "워크샵", EventKind.WORKSHOP);
    static final Map<String, Genre> GENRES = Map.ofEntries(Map.entry("힙합", Genre.HIPHOP),
            Map.entry("브레이킹", Genre.BREAKING), Map.entry("락킹", Genre.LOCKING), Map.entry("왁킹", Genre.WAACKING),
            Map.entry("하우스", Genre.HOUSE), Map.entry("팝핑", Genre.POPPING), Map.entry("크럼프", Genre.KRUMP),
            Map.entry("보깅", Genre.VOGUING), Map.entry("코레오그래피", Genre.CHOREOGRAPHY),
            Map.entry("걸스힙합", Genre.GIRLS_HIPHOP), Map.entry("댄스홀", Genre.DANCEHALL),
            Map.entry("소울", Genre.SOUL), Map.entry("텃팅", Genre.TUTTING), Map.entry("아프로", Genre.AFRO),
            Map.entry("올장르", Genre.ALL));
    static final Map<String, Region> REGIONS = Map.ofEntries(Map.entry("서울", Region.SEOUL),
            Map.entry("부산", Region.BUSAN), Map.entry("대구", Region.DAEGU), Map.entry("인천", Region.INCHEON),
            Map.entry("광주", Region.GWANGJU), Map.entry("대전", Region.DAEJEON), Map.entry("울산", Region.ULSAN),
            Map.entry("세종", Region.SEJONG), Map.entry("경기", Region.GYEONGGI), Map.entry("강원", Region.GANGWON),
            Map.entry("충북", Region.CHUNGBUK), Map.entry("충남", Region.CHUNGNAM), Map.entry("전북", Region.JEONBUK),
            Map.entry("전남", Region.JEONNAM), Map.entry("경북", Region.GYEONGBUK), Map.entry("경남", Region.GYEONGNAM),
            Map.entry("제주", Region.JEJU), Map.entry("제주시", Region.JEJU));
    private static final Map<String, CollectedDetails.Viewing> VIEWING = Map.of("관람 가능", CollectedDetails.Viewing.YES,
            "관람 불가", CollectedDetails.Viewing.NO, "문의 필요", CollectedDetails.Viewing.ASK);

    private static final String NONE = "해당 없음";
    static final String ONSITE = "현장 신청";
    static final String NO_APPLY = "신청 없음";
    /** 정리하면서 적은 우리끼리의 말. 공개되기 전에 사람이 보게 한다 */
    static final Pattern INTERNAL = regex("[^,\\n]*(?:미확인|안내 없음|확인 필요|미공지|원글|원본 캡션|원본 표기)[^,\\n]*");
    private static final Pattern HEADING = regex("\\[[^\\]]+\\]");
    private static final Pattern DATE = regex("(\\d{4})년 (\\d+)월 (\\d+)일 \\((.)\\)(?: (\\d{1,2}):(\\d\\d))?");
    private static final Pattern DAY = regex("(\\d{4})[-/.] ?(\\d{1,2})[-/.] ?(\\d{1,2})\\.?(?:[ T].*)?");
    private static final Pattern CLOSED = regex("(?:신청|인원|접수|예매)?\\s*마감");
    static final Pattern PHONE = regex("(?<![\\d.])(?:\\+82[-. ]?1\\d|0\\d{1,2})[-. )]?\\d{3,4}[-. ]?\\d{4}(?!\\d)");
    /** 주소가 없어도 되는 신청 링크 칸의 글 */
    private static final Pattern NO_LINK = Pattern.compile("DM|공지|입금|현장|프로필|" + NONE + "|" + NO_APPLY, Pattern.CASE_INSENSITIVE);
    private static final String WON = "(?:원|₩|￦|krw|won)";
    private static final Pattern MONEY = Pattern.compile("[₩￦]?\\s*(\\d[\\d,]*)\\s*" + WON + "?", Pattern.CASE_INSENSITIVE);
    private static final Pattern MONEY_IN_TEXT = Pattern.compile("[₩￦]\\s*(\\d[\\d,]*)|(\\d[\\d,]*)\\s*" + WON, Pattern.CASE_INSENSITIVE);
    /** 'JUDGE: 이름'. 수업 시간표의 '17:00'은 아니다 */
    private static final Pattern LABELED = regex("([^:]{1,40}?)\\s*:\\s*(?!\\d\\d(?!\\d))(.+)");
    private static final Pattern ROLE = Pattern.compile("(.*?)\\s*\\b(JUDGE|DJ|MC)S?\\s*(?:\\((.*)\\))?", Pattern.CASE_INSENSITIVE);
    private static final Pattern GUEST_SHOW = Pattern.compile(
            "(?:SPECIAL\\s+)?GUESTS?(?:\\s+SHOW(?:CASE)?)?(?:\\s*\\(.*\\))?|SHOWCASE|게스트(?:\\s*쇼)?", Pattern.CASE_INSENSITIVE);
    private static final List<String> LINEUP_ORDER = List.of("JUDGE", "DJ", "MC", "GUEST SHOW");
    private static final int PRICE_NOTE_MAX = 100;
    static final String DAYS = "월화수목금토일";
    private static final Pattern WEEKLY = regex("(?:매주\\s*)?([" + DAYS + "](?:요일)?(?:[,\\s]+[" + DAYS + "](?:요일)?)*)"
            + "(?:[,\\s]+(\\d{4}[-/.] ?\\d+[-/.] ?\\d+|\\d{4}년 \\d+월 \\d+일)\\.?(?: \\(.\\))?\\s*까지)?");

    private SheetEventConverter() {
    }

    /**
     * @param problems 비어 있지 않으면 넣을 수 없는 행 ({@code event}가 null)
     * @param look     넣을 수 있지만 사람이 한 번 볼 것
     */
    record Converted(EventController.@Nullable EventBody event, List<String> problems, List<String> look) {
    }

    static Converted convert(EventSheet.Row row) {
        if (row.prices() != null) {
            return SheetPageConverter.convert(row, row.prices());
        }
        List<String> bad = new ArrayList<>();
        List<String> look = new ArrayList<>();

        String title = row.title();
        if (title.isEmpty() || title.length() > 100) {
            bad.add("행사명 길이");
        }
        TreeSet<EventKind> kinds = codes("유형", value(row, EventSheet.KIND), KINDS, bad);
        if (kinds.isEmpty() && bad.stream().noneMatch(b -> b.startsWith("유형"))) {
            bad.add("유형 없음");
        }
        TreeSet<Genre> genres = codes("장르", value(row, EventSheet.GENRE), GENRES, bad);
        When when = when(row.text(EventSheet.WHEN), bad);

        WeeklyClass weekly = weekly(value(row, EventSheet.WEEKLY), bad);
        if (weekly != null && when != null && !weekly.days().contains(SceneTime.date(when.startsAt()).getDayOfWeek())) {
            bad.add("매주 요일에 첫 수업 날의 요일이 없음");
        }
        if (weekly != null && weekly.until() == null) {
            look.add("마지막 수업일이 없어 첫 수업부터 12주 동안 보임");
        }

        String area = value(row, EventSheet.AREA);
        Region region = REGIONS.get(area.split("\\s+")[0]);
        if (region == null) {
            bad.add(area.isEmpty() ? "지역 없음" : "지역을 알 수 없음: " + area);
        }
        String placeName = value(row, EventSheet.PLACE_NAME);
        if (placeName.isEmpty()) {
            bad.add("장소명 없음");
        }
        String address = value(row, EventSheet.ADDRESS);
        if (address.isEmpty()) {
            address = area;
            look.add("주소가 비어 지역만 보임");
        }
        tooLong("지역", area, 50, bad);
        tooLong("장소명", placeName, 100, bad);
        tooLong("주소", address, 200, bad);

        LocalDate checkedOn = day(row.text(EventSheet.CHECKED));
        if (checkedOn == null) {
            bad.add("마지막 확인 날짜");
        }
        List<CollectedDetails.CollectedHost> hosts = row.lines(EventSheet.HOST).stream().filter(l -> !l.text().equals(NONE))
                .map(l -> new CollectedDetails.CollectedHost(l.text(), url(l.url()))).toList();
        String hostName = hosts.stream().map(CollectedDetails.CollectedHost::name).collect(Collectors.joining(", "));
        if (hosts.isEmpty()) {
            bad.add("주최 없음");
        }
        tooLong("주최", hostName, 100, bad);

        List<CollectedDetails.CollectedPrice> prices = prices(value(row, EventSheet.PRICE), bad);

        // 신청
        String instagram = url(row.link(EventSheet.TITLE));
        List<CollectedDetails.CollectedLink> links = new ArrayList<>();
        for (EventSheet.Line line : row.lines(EventSheet.APPLY)) {
            String url = url(line.url());
            if (url != null) {
                links.add(new CollectedDetails.CollectedLink(line.text(), url));
            } else if (!NO_LINK.matcher(line.text()).find()) {
                look.add("신청 링크 칸에 주소가 없음: " + line.text());
            }
        }
        String external = links.isEmpty() ? instagram : links.getFirst().url();
        if (external == null) {
            bad.add("신청 주소도 인스타도 없음");
        }
        if (instagram == null) {
            look.add("인스타 원본 없음");
        }
        List<String> applyVia = list(value(row, EventSheet.APPLY_VIA));
        boolean onlyOnsite = applyVia.equals(List.of(ONSITE)) && links.isEmpty();

        String deadline = value(row, EventSheet.DEADLINE);
        LocalDate closesOn = day(deadline);
        String closesNote = closesOn != null || deadline.isEmpty() ? null : deadline;
        tooLong("마감일", closesNote, 50, bad);
        boolean closed = closesNote != null && CLOSED.matcher(closesNote).matches();
        LocalDate opensOn = optionalDay("신청 시작일", value(row, EventSheet.OPENS), bad);
        LocalDate earlyBirdOn = optionalDay("얼리버드 마감일", value(row, EventSheet.EARLY_BIRD), bad);

        // 글
        String rule = blocks(row.text(EventSheet.RULE));
        String eligibility = blocks(row.text(EventSheet.ELIGIBILITY));
        String notes = blocks(row.text(EventSheet.INFO));
        String lineup = lineup(blocks(row.text(EventSheet.LINEUP)));
        String contact = blocks(row.text(EventSheet.CONTACT));
        String format = blankToNull(value(row, EventSheet.FORMAT));
        tooLong("사이드와 룰", rule, 5000, bad);
        tooLong("참가 자격", eligibility, 3000, bad);
        tooLong("안내", notes, 3000, bad);
        tooLong("라인업", lineup, 3000, bad);
        tooLong("문의", contact, 300, bad);
        tooLong("형식 문구", format, 100, bad);
        String viewing = value(row, EventSheet.VIEWING);
        if (!viewing.isEmpty() && !VIEWING.containsKey(viewing)) {
            bad.add("관람 가능 칸은 관람 가능, 관람 불가, 문의 필요 중 하나: " + viewing);
        }
        String account = value(row, EventSheet.ACCOUNT).replaceFirst("^@", "");
        if (!account.isEmpty() && !account.matches("[\\w.]{1,30}")) {
            bad.add("출처 계정 " + account);
        }
        Matcher internal = INTERNAL.matcher(Stream.of(rule, eligibility, notes, lineup, contact, format)
                .filter(Objects::nonNull).collect(Collectors.joining("\n")));
        if (internal.find()) {
            look.add("우리끼리 쓰는 말: " + internal.group().strip());
        }
        if (Stream.of(EventSheet.RULE, EventSheet.ELIGIBILITY, EventSheet.INFO, EventSheet.LINEUP, EventSheet.CONTACT)
                .anyMatch(c -> PHONE.matcher(row.text(c)).find())) {
            look.add("전화번호는 빼고 넣음");
        }

        if (!bad.isEmpty() || when == null || region == null) {
            return new Converted(null, List.copyOf(bad), List.copyOf(look));
        }
        Instant closes = closesOn == null || onlyOnsite ? null : at(closesOn, Duration.ofHours(23).plusMinutes(59));
        Instant last = weekly == null ? when.endsAt() : WeeklyClass.lastEnd(new EventFields(when.startsAt(), when.endsAt(), region,
                placeName, address, ApplyMethod.EXTERNAL, false, external), weekly);
        if (closes != null && closes.isAfter(last)) {
            look.add("신청 마감이 행사 날보다 늦음");
            closes = last;
        }
        CollectedDetails details = new CollectedDetails(format, VIEWING.get(viewing), blankToNull(account), area, hosts,
                prices, links, applyVia, closesNote, closed, opensOn, earlyBirdOn, contact);
        boolean paid = prices.isEmpty() || prices.stream().anyMatch(p -> !p.amount().startsWith("무료"));
        return new Converted(new EventController.EventBody(null, List.copyOf(kinds), title, when.startsAt(),
                when.endsAt(), region, placeName, address, paid,
                onlyOnsite ? ApplyMethod.ONSITE : ApplyMethod.EXTERNAL, !onlyOnsite && applyVia.contains(ONSITE),
                onlyOnsite ? null : external, List.copyOf(genres), null, rule, eligibility, notes, instagram, lineup,
                closes, weekly, new EventController.SourceBody(hostName, checkedOn, priceNote(prices), when.known(), details)),
                List.of(), List.copyOf(look));
    }

    /** 그 행의 날짜. 칸의 모양이 다르면 null */
    static @Nullable LocalDate date(EventSheet.Row row) {
        if (row.prices() != null) {
            return day(row.text(EventSheet.WHEN).split(",", 2)[0].strip());
        }
        Matcher m = DATE.matcher(row.text(EventSheet.WHEN));
        return m.matches() ? date(m) : null;
    }

    private static @Nullable LocalDate date(Matcher m) {
        try {
            return LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
        } catch (DateTimeException | NumberFormatException e) {
            return null;
        }
    }

    private record When(Instant startsAt, Instant endsAt, TimeKnown known) {
    }

    /** 시트에는 시작만 있다. 끝은 그날 밤까지로 둔다 */
    private static @Nullable When when(String text, List<String> bad) {
        Matcher m = DATE.matcher(text);
        LocalDate date = m.matches() ? date(m) : null;
        if (date == null) {
            bad.add("날짜");
            return null;
        }
        if (DAYS.charAt(date.getDayOfWeek().getValue() - 1) != m.group(4).charAt(0)) {
            bad.add("요일이 날짜와 다름");
        }
        Instant nextDay = SceneTime.startOf(date.plusDays(1));
        if (m.group(5) == null) {
            return new When(SceneTime.startOf(date), nextDay, TimeKnown.DATE_ONLY);
        }
        int hours = Integer.parseInt(m.group(5));
        int minutes = Integer.parseInt(m.group(6));
        if (hours > 23 || minutes > 59) {
            bad.add("시작 시각");
            return null;
        }
        return new When(at(date, Duration.ofHours(hours).plusMinutes(minutes)), nextDay, TimeKnown.START_ONLY);
    }

    /** '화, 목'이나 '화, 목 2027/03/30까지' */
    private static @Nullable WeeklyClass weekly(String text, List<String> bad) {
        if (text.isEmpty()) {
            return null;
        }
        Matcher m = WEEKLY.matcher(text);
        LocalDate until = m.matches() && m.group(2) != null ? day(m.group(2).replaceAll("[년월] ?", "-").replace("일", "")) : null;
        if (!m.matches() || m.group(2) != null && until == null) {
            bad.add("매주 요일 " + text);
            return null;
        }
        return new WeeklyClass(Arrays.stream(m.group(1).split("[,\\s]+"))
                .map(d -> DayOfWeek.of(DAYS.indexOf(d.charAt(0)) + 1)).toList(), until);
    }

    static Instant at(LocalDate date, Duration time) {
        return SceneTime.startOf(date).plus(time);
    }

    /** 칸의 글자. '해당 없음'은 빈 칸과 같다 */
    private static String value(EventSheet.Row row, int column) {
        String text = row.text(column);
        return text.equals(NONE) ? "" : text;
    }

    static List<String> list(String text) {
        return Arrays.stream(text.split("[,\\n]")).map(String::strip).filter(v -> !v.isEmpty()).distinct().toList();
    }

    static <T extends Enum<T>> TreeSet<T> codes(String name, String text, Map<String, T> names, List<String> bad) {
        TreeSet<T> codes = new TreeSet<>();
        for (String value : list(text)) {
            T code = names.get(value);
            if (code == null) {
                bad.add(name + " " + value);
            } else {
                codes.add(code);
            }
        }
        return codes;
    }

    /** '그룹 | 구분 | 금액' 줄들 */
    private static List<CollectedDetails.CollectedPrice> prices(String text, List<String> bad) {
        List<CollectedDetails.CollectedPrice> prices = new ArrayList<>();
        for (String line : text.split("\n")) {
            if (line.isBlank()) {
                continue;
            }
            String[] parts = Arrays.stream(line.split("\\|", -1)).map(String::strip).toArray(String[]::new);
            if (parts.length != 3 || parts[0].isEmpty() || parts[2].isEmpty()
                    || Arrays.stream(parts).anyMatch(p -> p.length() > 100)) {
                bad.add("가격 줄 '" + line.strip() + "'");
                continue;
            }
            if (!parts[2].equals(NONE)) {
                prices.add(new CollectedDetails.CollectedPrice(parts[0], blankToNull(parts[1]), money(parts[2])));
            }
        }
        if (prices.size() > 40) {
            bad.add("가격 " + prices.size() + "줄");
        }
        return prices;
    }

    /** '₩8,000' · '25000' · '10,000krw' → '8,000원'. 금액이 아닌 글은 그대로 */
    static String money(String text) {
        Matcher whole = MONEY.matcher(text);
        if (whole.matches()) {
            String won = won(whole.group(1));
            return won.equals("0원") ? "무료" : won;
        }
        return MONEY_IN_TEXT.matcher(text).replaceAll(m -> won(m.group(1) != null ? m.group(1) : m.group(2)));
    }

    static String won(String digits) {
        String number = digits.replace(",", "");
        return number.length() > 9 ? digits + "원" : "%,d원".formatted(Integer.parseInt(number));
    }

    /** 가격 줄을 모르는 앱과 공유 페이지에 보일 한 줄 */
    static String priceNote(List<CollectedDetails.CollectedPrice> prices) {
        if (prices.isEmpty()) {
            return "가격 미공개";
        }
        String note = "";
        for (CollectedDetails.CollectedPrice p : prices) {
            String one = Stream.of(p.group(), p.label(), p.amount()).filter(Objects::nonNull).distinct().collect(Collectors.joining(" "));
            String next = note.isEmpty() ? one : note + ", " + one;
            if (next.length() > PRICE_NOTE_MAX - 2) {
                return note.isEmpty() ? "유료" : note + " 외";
            }
            note = next;
        }
        return note;
    }

    /** '[머리글]'과 '- 항목' 줄들. '해당 없음'인 항목과 그것만 있던 머리글, 전화번호를 뺀다 */
    static @Nullable String blocks(String text) {
        List<String> kept = new ArrayList<>();
        String heading = null;
        for (String raw : text.split("\n")) {
            String line = PHONE.matcher(raw).replaceAll("").strip();
            if (HEADING.matcher(line).matches()) {
                heading = line;
                continue;
            }
            Matcher inline = HEADING.matcher(line);
            String body = inline.lookingAt() ? line.substring(inline.end()) : line;
            body = body.replaceFirst("^\\s*-\\s*", "").strip();
            if (body.isEmpty() || body.equals(NONE)) {
                continue;
            }
            if (heading != null) {
                kept.add(heading);
                heading = null;
            }
            kept.add(line);
        }
        return blankToNull(String.join("\n", kept));
    }

    /** 이름표를 JUDGE · DJ · MC · GUEST SHOW로 맞추고 그 순서로. 'POPPING JUDGE'는 'JUDGE (POPPING)'. 나머지는 뒤에 그대로 */
    private static @Nullable String lineup(@Nullable String text) {
        if (text == null) {
            return null;
        }
        record Entry(int order, String line) {
        }
        List<Entry> entries = new ArrayList<>();
        for (String line : text.split("\n")) {
            Matcher m = LABELED.matcher(line);
            if (!m.matches()) {
                entries.add(new Entry(LINEUP_ORDER.size(), line));
                continue;
            }
            String label = m.group(1).strip();
            String note = null;
            Matcher role = ROLE.matcher(label);
            if (role.matches()) {
                note = blankToNull(role.group(1).isBlank() ? role.group(3) : role.group(1).strip());
                label = role.group(2);
            } else if (GUEST_SHOW.matcher(label).matches()) {
                label = "GUEST SHOW";
            }
            label = label.toUpperCase(Locale.ROOT);
            int order = LINEUP_ORDER.indexOf(label);
            entries.add(new Entry(order < 0 ? LINEUP_ORDER.size() : order,
                    label + (note == null ? "" : " (" + note + ")") + ": " + m.group(2)));
        }
        return entries.stream().sorted(Comparator.comparingInt(Entry::order)).map(Entry::line)
                .collect(Collectors.joining("\n"));
    }

    /** 따라다니는 표시(utm 등)와 '#' 뒤를 뺀 주소. http(s)가 아니면 null */
    static @Nullable String url(@Nullable String link) {
        if (link == null || !link.strip().matches("(?i)https?://\\S+")) {
            return null;
        }
        String url = link.strip().split("#", 2)[0];
        int question = url.indexOf('?');
        if (question < 0) {
            return url;
        }
        String query = Arrays.stream(url.substring(question + 1).split("&"))
                .filter(pair -> !pair.isEmpty())
                .map(pair -> pair.split("=", 2))
                .map(pair -> new String[] {decode(pair[0]), pair.length > 1 ? decode(pair[1]) : ""})
                .filter(pair -> !pair[0].startsWith("utm_") && !List.of("fbclid", "igsh", "edit_requested").contains(pair[0]))
                .map(pair -> encode(pair[0]) + "=" + encode(pair[1]))
                .collect(Collectors.joining("&"));
        return url.substring(0, question) + (query.isEmpty() ? "" : "?" + query);
    }

    private static String decode(String text) {
        try {
            return URLDecoder.decode(text, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return text;
        }
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("*", "%2A").replace("%7E", "~");
    }

    /** '2026-12-24' · '2026/12/24' · '2026. 12. 24' · '2026-12-24 17:17' */
    static @Nullable LocalDate day(String text) {
        Matcher m = DAY.matcher(text);
        return m.matches() ? date(m) : null;
    }

    private static @Nullable LocalDate optionalDay(String name, String text, List<String> bad) {
        LocalDate day = day(text);
        if (day == null && !text.isEmpty()) {
            bad.add(name + " " + text);
        }
        return day;
    }

    static void tooLong(String name, @Nullable String text, int max, List<String> bad) {
        if (text != null && text.length() > max) {
            bad.add(name + " " + text.length() + "자");
        }
    }

    static @Nullable String blankToNull(@Nullable String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    /** 앞뒤 공백을 떼고 NFC로 */
    static String clean(@Nullable String text) {
        return text == null ? "" : Normalizer.normalize(text.strip(), Normalizer.Form.NFC);
    }

    private static Pattern regex(String regex) {
        return Pattern.compile(regex, Pattern.UNIX_LINES);
    }
}
