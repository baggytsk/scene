package scene.event;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import scene.common.code.Genre;
import scene.common.code.Region;
import scene.common.time.SceneTime;
import scene.event.CollectedDetails.CollectedHost;
import scene.event.CollectedDetails.CollectedLink;
import scene.event.CollectedDetails.CollectedPage;
import scene.event.CollectedDetails.CollectedPrice;
import scene.event.CollectedDetails.CollectedSale;
import scene.event.CollectedDetails.Qualify;
import scene.event.CollectedDetails.SaleState;

/**
 * '행사' 탭의 한 행과 '가격' 탭의 줄들을 행사 칸으로 바꾼다. 빈 칸은 아직 모르는 것, '없음'은 원본에 없다고 확인한 것이다.
 * 나눠 둔 칸을 모르는 앱과 공유 페이지를 위해 합친 글과 마감도 함께 채운다
 */
final class SheetPageConverter {

    private static final String NONE = "없음";
    private static final String YES = "예";
    private static final String DM = "DM";
    /** 행사에 딸린 자리. 행사를 신청할 수 있는지와는 상관없다 */
    private static final String AFTER_PARTY = "뒷풀이";
    private static final String VIEWING = "관람";
    /** 금액 칸이 '없음'이거나 비었을 때 */
    static final String NO_AMOUNT = "가격 미공개";
    private static final Map<String, SaleState> STATES = Map.of("매진", SaleState.SOLD_OUT, "마감", SaleState.CLOSED,
            "판매 안 함", SaleState.NOT_SOLD);
    private static final Map<String, Qualify> QUALIFY = Map.of(NONE, Qualify.NONE, "추천", Qualify.RECOMMENDED, "전공", Qualify.MAJOR,
            "장르", Qualify.GENRE, "팀", Qualify.TEAM, "나이", Qualify.AGE, "선착순", Qualify.FIRST_COME);
    private static final Pattern TIME = Pattern.compile("(?:(오전|오후)\\s*)?(\\d{1,2}):(\\d\\d)(?::\\d\\d)?");
    private static final Pattern AMOUNT = Pattern.compile("[₩￦]?\\s*(\\d{1,9}|\\d{1,3}(?:,\\d{3}){1,2})\\s*원?");
    private static final Pattern HOST = Pattern.compile("(.*?)\\s*@([\\w.]{1,30})");
    /** 은행 이름 가까이의 긴 숫자나, 전화번호를 뺀 뒤에 남은 '123-45-678901' */
    private static final Pattern BANK_ACCOUNT = Pattern.compile(
            "(?:은행|뱅크|농협|신협|새마을금고|우체국|국민|신한|우리|하나|기업|토스)[^\\n]{0,12}?\\d[\\d -]{8,}\\d|(?<!\\d)\\d{2,6}-\\d{2,6}-\\d{5,8}(?!\\d)");

    private SheetPageConverter() {
    }

    static SheetEventConverter.Converted convert(EventSheet.Row row, List<EventSheet.Row> priceRows) {
        List<String> bad = new ArrayList<>();
        List<String> look = new ArrayList<>();
        if (row.text(EventSheet.ID).isEmpty()) {
            bad.add("행사 ID 없음");
        } else if (!row.text(EventSheet.SAME_ID).isEmpty()) {
            bad.add("같은 행사 ID가 또 있음: " + row.text(EventSheet.ID));
        }
        String title = row.title();
        if (title.isEmpty() || title.length() > 100) {
            bad.add("행사명 길이");
        }
        String kindText = value(row, EventSheet.KIND);
        TreeSet<EventKind> kinds = SheetEventConverter.codes("유형", kindText, SheetEventConverter.KINDS, bad);
        if (kinds.isEmpty() && bad.stream().noneMatch(b -> b.startsWith("유형"))) {
            bad.add("유형 없음");
        }
        EventKind mainKind = SheetEventConverter.list(kindText).stream().map(SheetEventConverter.KINDS::get)
                .filter(Objects::nonNull).findFirst().orElse(null);
        TreeSet<Genre> genres = SheetEventConverter.codes("장르", value(row, EventSheet.GENRE), SheetEventConverter.GENRES, bad);
        When when = when(row, kinds, bad);

        // 장소
        String area = value(row, EventSheet.AREA);
        Region region = SheetEventConverter.REGIONS.get(area.split("\\s+")[0]);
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
        }
        String placeNote = SheetEventConverter.blankToNull(value(row, EventSheet.PLACE_NOTE));
        String entry = SheetEventConverter.blankToNull(value(row, EventSheet.ENTRY));
        LocalDate checkedOn = SheetEventConverter.day(row.text(EventSheet.CHECKED));
        if (checkedOn == null) {
            bad.add("마지막 확인 날짜");
        }

        List<CollectedHost> hosts = row.lines(EventSheet.HOST).stream().filter(l -> !l.text().equals(NONE))
                .map(SheetPageConverter::host).toList();
        String hostName = hosts.stream().map(CollectedHost::name).collect(Collectors.joining(", "));
        if (hosts.isEmpty()) {
            bad.add("주최 없음");
        }

        // 글
        String intro = text(row, EventSheet.INTRO);
        String rule = text(row, EventSheet.RULE);
        String timetable = text(row, EventSheet.TIMETABLE);
        String prize = text(row, EventSheet.PRIZE);
        String description = joined(intro, rule, timetable, prize);
        String eligibility = text(row, EventSheet.ELIGIBILITY);
        String notes = text(row, EventSheet.INFO);
        String lineup = text(row, EventSheet.LINEUP);
        String contact = text(row, EventSheet.CONTACT);
        String format = SheetEventConverter.blankToNull(value(row, EventSheet.FORMAT));
        List<Qualify> qualify = new ArrayList<>();
        for (String q : SheetEventConverter.list(row.text(EventSheet.QUALIFY))) {
            if (QUALIFY.containsKey(q)) {
                qualify.add(QUALIFY.get(q));
            } else {
                bad.add("자격 조건 " + q);
            }
        }
        if (qualify.contains(Qualify.NONE) && (qualify.size() > 1 || eligibility != null)) {
            bad.add("자격 조건은 없음인데 참가 자격이 있음");
        }
        if (qualify.isEmpty() && eligibility != null) {
            look.add("자격 조건이 비어 참가 자격이 노란색으로 보임");
        }
        SheetEventConverter.tooLong("지역", area, 50, bad);
        SheetEventConverter.tooLong("장소명", placeName, 100, bad);
        SheetEventConverter.tooLong("주소", address, 200, bad);
        SheetEventConverter.tooLong("장소 안내", placeNote, 200, bad);
        SheetEventConverter.tooLong("입장 · 접수", entry, 100, bad);
        SheetEventConverter.tooLong("주최", hostName, 100, bad);
        SheetEventConverter.tooLong("소개, 룰, 타임테이블, 상금을 더해", description, 5000, bad);
        SheetEventConverter.tooLong("참가 자격", eligibility, 3000, bad);
        SheetEventConverter.tooLong("안내", notes, 3000, bad);
        SheetEventConverter.tooLong("라인업", lineup, 3000, bad);
        SheetEventConverter.tooLong("문의", contact, 300, bad);
        SheetEventConverter.tooLong("형식 문구", format, 100, bad);
        String account = value(row, EventSheet.ACCOUNT).replaceFirst("^@", "");
        if (!account.isEmpty() && !account.matches("[\\w.]{1,30}")) {
            bad.add("출처 계정 " + account);
        }

        List<CollectedPrice> prices = new ArrayList<>();
        for (EventSheet.Row line : priceRows) {
            CollectedPrice price = price(line, bad);
            if (price != null) {
                prices.add(price);
            }
        }
        if (prices.size() > 40) {
            bad.add("가격 " + prices.size() + "줄");
        }
        if (priceRows.isEmpty()) {
            look.add("가격 탭에 줄이 없음");
        }

        String all = Stream.of(description, eligibility, notes, lineup, contact, format, entry, placeNote, address,
                prices.stream().map(p -> p.sale().condition()).filter(Objects::nonNull).collect(Collectors.joining("\n")))
                .filter(Objects::nonNull).collect(Collectors.joining("\n"));
        if (BANK_ACCOUNT.matcher(all).find()) {
            bad.add("계좌번호로 보이는 숫자가 있음");
        }
        Matcher internal = SheetEventConverter.INTERNAL.matcher(all);
        if (internal.find()) {
            look.add("우리끼리 쓰는 말: " + internal.group().strip());
        }
        if (Stream.of(EventSheet.INTRO, EventSheet.RULE, EventSheet.TIMETABLE, EventSheet.PRIZE, EventSheet.ELIGIBILITY,
                EventSheet.INFO, EventSheet.LINEUP, EventSheet.CONTACT)
                .anyMatch(c -> SheetEventConverter.PHONE.matcher(row.text(c)).find())) {
            look.add("전화번호는 빼고 넣음");
        }
        if (!value(row, EventSheet.UNKNOWN).isEmpty()) {
            look.add("못 찾은 정보: " + value(row, EventSheet.UNKNOWN));
        }

        String instagram = SheetEventConverter.url(row.link(EventSheet.TITLE));
        Apply apply = apply(prices, instagram);
        if (apply.method() == ApplyMethod.EXTERNAL && apply.url() == null) {
            bad.add("신청 주소도 인스타도 없음");
        }
        if (instagram == null) {
            look.add("인스타 원본 없음");
        }
        if (!bad.isEmpty() || when == null || region == null) {
            return new SheetEventConverter.Converted(null, List.copyOf(bad), List.copyOf(look));
        }
        Instant closes = apply.closes();
        Instant last = WeeklyClass.lastEnd(new EventFields(when.startsAt(), when.endsAt(), region, placeName, address,
                apply.method(), false, apply.url()), when.weekly());
        if (closes != null && closes.isAfter(last)) {
            look.add("신청 마감이 행사 날보다 늦음");
            closes = last;
        }
        boolean paid = main(prices).isEmpty() || main(prices).stream().anyMatch(p -> !Objects.equals(p.sale().won(), 0));
        boolean viewing = main(prices).stream().anyMatch(p -> p.group().equals(VIEWING) && p.sale().state() != SaleState.NOT_SOLD)
                && main(prices).stream().anyMatch(p -> !p.group().equals(VIEWING));
        CollectedPage page = new CollectedPage(mainKind, when.dates(), entry, placeNote, qualify, intro, rule, timetable, prize);
        CollectedDetails details = new CollectedDetails(format, viewing ? CollectedDetails.Viewing.YES : null,
                SheetEventConverter.blankToNull(account), area, hosts, prices, apply.links(), apply.via(), apply.closesNote(),
                apply.closesNote() != null, apply.opensOn(), null, contact, page);
        return new SheetEventConverter.Converted(new EventController.EventBody(null, List.copyOf(kinds), title, when.startsAt(),
                when.endsAt(), region, placeName, address, paid, apply.method(), apply.onsiteAlso(), apply.url(),
                List.copyOf(genres), null, description, eligibility, notes, instagram, lineup, closes, when.weekly(),
                new EventController.SourceBody(hostName, checkedOn, SheetEventConverter.priceNote(prices), when.known(), details)),
                List.of(), List.copyOf(look));
    }

    private static String value(EventSheet.Row row, int column) {
        String text = row.text(column);
        return text.equals(NONE) ? "" : text;
    }

    private static @Nullable String text(EventSheet.Row row, int column) {
        return SheetEventConverter.blocks(value(row, column));
    }

    /** 나눠 둔 글을 머리글로 이어 붙인다. 머리글 없이 시작하는 글이 하나뿐이면 그대로 */
    private static @Nullable String joined(@Nullable String intro, @Nullable String rule, @Nullable String timetable, @Nullable String prize) {
        List<String> parts = new ArrayList<>();
        if (intro != null) {
            parts.add(intro.startsWith("[") || rule == null && timetable == null && prize == null && !intro.contains("\n[")
                    ? intro : "[소개]\n" + intro);
        }
        Map<String, @Nullable String> rest = new LinkedHashMap<>();
        rest.put("룰", rule);
        rest.put("타임테이블", timetable);
        rest.put("상금", prize);
        rest.forEach((name, text) -> {
            if (text != null) {
                parts.add(text.startsWith("[") ? text : "[" + name + "]\n" + text);
            }
        });
        return parts.isEmpty() ? null : String.join("\n", parts);
    }

    private record When(List<LocalDate> dates, Instant startsAt, Instant endsAt, TimeKnown known, @Nullable WeeklyClass weekly) {
    }

    /** 수업이 여러 날이면 첫날과 요일로, 다른 행사가 여러 날이면 첫날부터 마지막 날까지로 둔다 */
    private static @Nullable When when(EventSheet.Row row, Set<EventKind> kinds, List<String> bad) {
        List<LocalDate> dates = new ArrayList<>();
        for (String one : SheetEventConverter.list(row.text(EventSheet.WHEN))) {
            LocalDate day = SheetEventConverter.day(one);
            if (day == null || !dates.isEmpty() && !day.isAfter(dates.getLast())) {
                bad.add(day == null ? "날짜 " + one : "날짜 순서 " + one);
                return null;
            }
            dates.add(day);
        }
        if (dates.isEmpty()) {
            bad.add("날짜 없음");
            return null;
        }
        if (dates.size() > 60) {
            bad.add("날짜 " + dates.size() + "개");
            return null;
        }
        Duration start = time("시작", value(row, EventSheet.START), bad);
        Duration end = time("끝", value(row, EventSheet.END), bad);
        boolean lesson = kinds.contains(EventKind.CLASS) || kinds.contains(EventKind.WORKSHOP);
        WeeklyClass weekly = dates.size() == 1 || !lesson ? null
                : new WeeklyClass(dates.stream().map(LocalDate::getDayOfWeek).toList(), dates.getLast());
        LocalDate last = weekly == null ? dates.getLast() : dates.getFirst();
        if (start == null) {
            return new When(dates, SceneTime.startOf(dates.getFirst()), SceneTime.startOf(dates.getFirst().plusDays(1)),
                    TimeKnown.DATE_ONLY, weekly);
        }
        Instant startsAt = SheetEventConverter.at(dates.getFirst(), start);
        if (end == null) {
            return new When(dates, startsAt, SceneTime.startOf(dates.getFirst().plusDays(1)), TimeKnown.START_ONLY, weekly);
        }
        // 자정을 넘겨 끝나는 파티
        Instant endsAt = SheetEventConverter.at(end.compareTo(start) > 0 ? last : last.plusDays(1), end);
        return new When(dates, startsAt, endsAt, TimeKnown.FULL, weekly);
    }

    private static @Nullable Duration time(String name, String text, List<String> bad) {
        if (text.isEmpty()) {
            return null;
        }
        Matcher m = TIME.matcher(text);
        int hours = m.matches() ? Integer.parseInt(m.group(2)) : 99;
        if (hours <= 12 && m.group(1) != null) {
            hours = hours % 12 + (m.group(1).equals("오후") ? 12 : 0);
        }
        if (hours > 24 || Integer.parseInt(m.group(3)) > 59 || hours == 24 && !m.group(3).equals("00")) {
            bad.add(name + " 시각 " + text);
            return null;
        }
        return Duration.ofHours(hours).plusMinutes(Integer.parseInt(m.group(3)));
    }

    /** 'GROOVE @groove_crew' → 이름과 프로필. 계정만 적었으면 계정이 이름이다 */
    private static CollectedHost host(EventSheet.Line line) {
        Matcher m = HOST.matcher(line.text());
        if (!m.matches()) {
            return new CollectedHost(line.text(), SheetEventConverter.url(line.url()));
        }
        return new CollectedHost(m.group(1).isEmpty() ? "@" + m.group(2) : m.group(1), "https://www.instagram.com/" + m.group(2) + "/");
    }

    private static @Nullable CollectedPrice price(EventSheet.Row row, List<String> bad) {
        int before = bad.size();
        String where = "가격 탭 " + row.number() + "행 ";
        String group = value(row, EventSheet.PRICE_GROUP);
        String name = value(row, EventSheet.PRICE_NAME);
        if (group.isEmpty()) {
            bad.add(where + "구분 없음");
        }
        String amount = value(row, EventSheet.PRICE_AMOUNT);
        Matcher number = AMOUNT.matcher(amount);
        Integer won = number.matches() ? Integer.valueOf(number.group(1).replace(",", "")) : null;
        String state = value(row, EventSheet.PRICE_STATE);
        if (!state.isEmpty() && !STATES.containsKey(state)) {
            bad.add(where + "판매 상태 " + state);
        }
        Duration closesAt = time(where + "마감", value(row, EventSheet.PRICE_CLOSES_AT), bad);
        LocalDate opensOn = day(where + "신청 시작일", value(row, EventSheet.PRICE_OPENS), bad);
        LocalDate closesOn = day(where + "신청 마감일", value(row, EventSheet.PRICE_CLOSES), bad);
        if (opensOn != null && closesOn != null && opensOn.isAfter(closesOn)) {
            bad.add(where + "신청 시작일이 마감일보다 늦음");
        }
        String via = value(row, EventSheet.PRICE_VIA);
        String link = row.link(EventSheet.PRICE_URL);
        String urlText = link == null ? value(row, EventSheet.PRICE_URL) : link;
        String url = SheetEventConverter.url(urlText);
        if (url == null && !urlText.isEmpty()) {
            bad.add(where + "신청 링크 " + urlText);
        }
        String condition = SheetEventConverter.blankToNull(SheetEventConverter.PHONE.matcher(value(row, EventSheet.PRICE_CONDITION)).replaceAll(""));
        SheetEventConverter.tooLong(where + "구분", group, 100, bad);
        SheetEventConverter.tooLong(where + "이름", name, 100, bad);
        SheetEventConverter.tooLong(where + "금액", amount, 100, bad);
        SheetEventConverter.tooLong(where + "조건", condition, 200, bad);
        SheetEventConverter.tooLong(where + "신청 방법", via, 30, bad);
        if (bad.size() > before) {
            return null;
        }
        String shown = won != null ? won == 0 ? "무료" : SheetEventConverter.won(String.valueOf(won)) : amount.isEmpty() ? NO_AMOUNT : amount;
        return new CollectedPrice(group, name.isEmpty() || name.equals(group) ? null : name, shown, new CollectedSale(won, condition, opensOn,
                closesOn, closesAt == null ? null : "%02d:%02d".formatted(closesAt.toHours(), closesAt.toMinutesPart()), STATES.get(state),
                value(row, EventSheet.PRICE_ONSITE).equals(YES) || via.equals("현장"), SheetEventConverter.blankToNull(via), url,
                value(row, EventSheet.PRICE_PICK_DATE).equals(YES)));
    }

    private static @Nullable LocalDate day(String name, String text, List<String> bad) {
        LocalDate day = SheetEventConverter.day(text);
        if (day == null && !text.isEmpty()) {
            bad.add(name + " " + text);
        }
        return day;
    }

    private static List<CollectedPrice> main(List<CollectedPrice> prices) {
        return prices.stream().filter(p -> !p.group().equals(AFTER_PARTY)).toList();
    }

    /**
     * 행사 하나로 본 신청.
     *
     * @param closesNote 마감일과 상관없이 모두 닫혔을 때의 말
     */
    private record Apply(ApplyMethod method, boolean onsiteAlso, @Nullable String url, List<CollectedLink> links, List<String> via,
            @Nullable Instant closes, @Nullable String closesNote, @Nullable LocalDate opensOn) {
    }

    private static Apply apply(List<CollectedPrice> prices, @Nullable String instagram) {
        List<CollectedPrice> ahead = main(prices).stream().filter(p -> !p.sale().onsite() && p.sale().state() != SaleState.NOT_SOLD).toList();
        boolean onsite = main(prices).stream().anyMatch(p -> p.sale().onsite() && p.sale().state() == null);
        List<CollectedPrice> open = ahead.stream().filter(p -> p.sale().state() == null).toList();
        Map<String, Set<String>> groups = new LinkedHashMap<>();
        Map<String, String> ways = new LinkedHashMap<>();
        for (CollectedPrice p : open.isEmpty() ? ahead : open) {
            if (p.sale().url() != null) {
                groups.computeIfAbsent(p.sale().url(), u -> new LinkedHashSet<>()).add(p.group());
                ways.putIfAbsent(p.sale().url(), p.sale().via() == null ? "신청 페이지" : p.sale().via());
            }
        }
        List<CollectedLink> links = groups.entrySet().stream().limit(10)
                .map(e -> new CollectedLink(groups.size() == 1 ? ways.get(e.getKey())
                        : String.join(", ", e.getValue()) + " " + ways.get(e.getKey()), e.getKey())).toList();
        if (ahead.isEmpty() && onsite) {
            return new Apply(ApplyMethod.ONSITE, false, null, List.of(), List.of("현장 신청"), null, null, null);
        }
        List<String> via = Stream.concat(ahead.stream().map(p -> p.sale().via()).filter(Objects::nonNull)
                .map(v -> v.equals(DM) ? "DM 신청" : v),
                onsite ? Stream.of("현장 신청") : Stream.empty()).distinct().limit(10).toList();
        String note = ahead.isEmpty() || !open.isEmpty() ? null
                : ahead.stream().anyMatch(p -> p.sale().state() == SaleState.SOLD_OUT) ? "전석 매진" : "신청 마감";
        Instant closes = open.isEmpty() || open.stream().anyMatch(p -> p.sale().closesOn() == null) ? null
                : open.stream().map(SheetPageConverter::closes).max(Comparator.naturalOrder()).orElseThrow();
        LocalDate opensOn = open.isEmpty() || open.stream().anyMatch(p -> p.sale().opensOn() == null) ? null
                : open.stream().map(p -> p.sale().opensOn()).min(Comparator.naturalOrder()).orElseThrow();
        return new Apply(ApplyMethod.EXTERNAL, onsite, links.isEmpty() ? instagram : links.getFirst().url(), links, via, closes, note, opensOn);
    }

    private static Instant closes(CollectedPrice price) {
        String at = price.sale().closesAt();
        return SheetEventConverter.at(Objects.requireNonNull(price.sale().closesOn()), at == null ? Duration.ofHours(23).plusMinutes(59)
                : Duration.ofHours(Integer.parseInt(at.substring(0, 2))).plusMinutes(Integer.parseInt(at.substring(3))));
    }
}
