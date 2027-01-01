package scene.event;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.time.SceneTime;
import tools.jackson.databind.JsonNode;

/**
 * 행사 시트 읽기 · 쓰기. '행사'와 '가격' 탭이 있으면 그 둘을, 없으면 '행사 (진행 중)' 탭을 읽는다. 어느 쪽이든 칸은 같은 번호로 부른다.
 * 쓰는 칸은 등록 판단 · 메모 · 등록 일시 셋뿐이다
 */
@Component
class EventSheet {

    static final int JUDGMENT = 0;
    static final int TITLE = 2;
    static final int APPLY = 3;
    static final int KIND = 4;
    static final int HOST = 5;
    static final int GENRE = 6;
    static final int WHEN = 7;
    static final int RULE = 9;
    static final int PRICE = 10;
    static final int DEADLINE = 11;
    private static final int MEMO = 12;
    static final int CHECKED = 13;
    static final int POSTER = 14;
    static final int REGISTERED = 15;
    static final int FORMAT = 16;
    static final int VIEWING = 17;
    static final int ACCOUNT = 18;
    static final int AREA = 19;
    static final int PLACE_NAME = 20;
    static final int ADDRESS = 21;
    static final int ELIGIBILITY = 22;
    static final int LINEUP = 23;
    static final int INFO = 24;
    static final int CONTACT = 25;
    static final int APPLY_VIA = 26;
    static final int OPENS = 27;
    static final int EARLY_BIRD = 28;
    static final int WEEKLY = 29;
    // '행사' 탭에만 있는 칸. 시트의 자리가 아니라 부르는 번호다
    static final int ID = 100;
    static final int START = 101;
    static final int END = 102;
    static final int ENTRY = 103;
    static final int PLACE_NOTE = 104;
    static final int QUALIFY = 105;
    static final int INTRO = 106;
    static final int TIMETABLE = 107;
    static final int PRIZE = 108;
    static final int INSTAGRAM = 109;
    private static final int CHECKED_AT = 110;
    static final int UNKNOWN = 111;
    /** 시트에 없는 칸: 같은 행사 ID가 또 있으면 글자가 있다 */
    static final int SAME_ID = 112;

    /** 넣기로 한 판단. '공지 대기' 같은 나머지는 읽지 않는다 */
    static final String PLANNED = "등록 예정";
    static final String DONE = "등록 완료";
    /** 시트를 고쳐야 넣을 수 있는 새 행사. 사람이 고친 뒤 등록 예정으로 되돌린다 */
    static final String WAITING = "판단 대기";
    /** 이미 올린 행사에 새 정보가 들어와 시트를 고쳐 다시 반영할 것. 바뀐 내용을 반영한 뒤에만 등록 완료로 바꾼다 */
    static final String STALE = "최신화 필요";
    /** 앱에 쓰지 않아 달라고 하지 않는 칸: 구분 · 장소(지역 · 장소명 · 주소가 정본) */
    private static final Set<Integer> UNUSED = Set.of(1, 8);
    private static final String READ_FIELDS = "formattedValue,hyperlink,textFormatRuns(startIndex,format(link))";
    private static final String FAILED = "등록 실패: ";
    static final List<String> HEADER = List.of("등록 판단", "구분", "행사명", "신청 링크", "유형", "주최", "장르",
            "날짜와 시작 시간", "장소", "사이드와 룰", "가격", "신청 마감일", "메모", "마지막 확인", "포스터", "등록 일시",
            "형식 문구", "관람 가능", "출처 계정", "지역", "장소명", "주소", "참가 자격", "라인업", "안내", "문의", "신청 방식",
            "신청 시작일", "얼리버드 마감일", "매주 요일");
    /** '가격' 탭의 칸. 여기서는 시트의 자리 그대로다 */
    static final List<String> PRICE_HEADER = List.of("행사 ID", "구분", "이름", "금액", "조건", "신청 시작일", "신청 마감일",
            "마감 시각", "판매 상태", "현장", "신청 방법", "신청 링크", "날짜 고르기", "확인한 곳");
    static final int PRICE_GROUP = 1;
    static final int PRICE_NAME = 2;
    static final int PRICE_AMOUNT = 3;
    static final int PRICE_CONDITION = 4;
    static final int PRICE_OPENS = 5;
    static final int PRICE_CLOSES = 6;
    static final int PRICE_CLOSES_AT = 7;
    static final int PRICE_STATE = 8;
    static final int PRICE_ONSITE = 9;
    static final int PRICE_VIA = 10;
    static final int PRICE_URL = 11;
    static final int PRICE_PICK_DATE = 12;
    private static final String PRICE_TAB = "가격";
    private static final LocalDate SHEET_EPOCH = LocalDate.of(1899, 12, 30);

    /** @param keys 시트의 자리마다 부르는 번호 */
    record Layout(String tab, List<String> header, List<Integer> keys) {

        private String range(int from, int to) {
            return "'" + tab + "'!" + letters(from) + "1:" + letters(to);
        }

        /** 읽지 않는 칸을 건너뛴 범위들 */
        private List<String> ranges(Set<Integer> skipped) {
            List<String> ranges = new ArrayList<>();
            for (int from = 0; from < keys.size(); from++) {
                int to = from;
                while (to < keys.size() && !skipped.contains(keys.get(to))) {
                    to++;
                }
                if (to > from) {
                    ranges.add(range(from, to - 1));
                }
                from = to;
            }
            return ranges;
        }

        private static String letters(int column) {
            return (column < 26 ? "" : String.valueOf((char) ('A' + column / 26 - 1))) + (char) ('A' + column % 26);
        }
    }

    static final Layout ONE_TAB = new Layout("행사 (진행 중)", HEADER, IntStream.range(0, HEADER.size()).boxed().toList());
    static final Layout TWO_TABS = new Layout("행사", List.of("행사 ID", "등록 판단", "유형", "행사명", "형식 문구", "장르", "날짜",
            "시작", "끝", "입장 · 접수", "지역", "장소명", "주소", "장소 안내", "참가 자격", "자격 조건", "라인업", "소개", "룰",
            "타임테이블", "상금", "안내", "주최", "문의", "포스터", "인스타 원본", "출처 계정", "확인한 곳", "마지막 확인",
            "못 찾은 정보", "메모", "등록 일시"),
            List.of(ID, JUDGMENT, KIND, TITLE, FORMAT, GENRE, WHEN, START, END, ENTRY, AREA, PLACE_NAME, ADDRESS, PLACE_NOTE,
                    ELIGIBILITY, QUALIFY, LINEUP, INTRO, RULE, TIMETABLE, PRIZE, INFO, HOST, CONTACT, POSTER, INSTAGRAM,
                    ACCOUNT, CHECKED_AT, CHECKED, UNKNOWN, MEMO, REGISTERED));
    private static final Layout PRICES = new Layout(PRICE_TAB, PRICE_HEADER, IntStream.range(0, PRICE_HEADER.size()).boxed().toList());

    private final GoogleClient google;

    EventSheet(GoogleClient google) {
        this.google = google;
    }

    /**
     * @param text 화면에 보이는 글자
     * @param plain 식 · 링크 · 부분 서식이 없는 글자이거나 빈 칸
     */
    private record Cell(String text, @Nullable String link, List<Run> runs, boolean plain) {
    }

    /** 칸 안에서 {@code start}번째 글자부터의 링크 (없으면 null) */
    private record Run(int start, @Nullable String url) {
    }

    /** 칸의 한 줄과 거기 걸린 링크 */
    record Line(String text, @Nullable String url) {
    }

    /**
     * 시트의 한 행.
     *
     * @param number 시트에 보이는 행 번호
     * @param prices 이 행사의 '가격' 탭 줄들. 탭이 하나인 시트면 없다
     */
    record Row(int number, Map<Integer, Cell> cells, @Nullable List<Row> prices) {

        /** 테스트용 */
        static Row of(int number, Map<Integer, String> texts, Map<Integer, String> links) {
            Map<Integer, Cell> cells = new TreeMap<>();
            texts.forEach((column, text) -> cells.put(column, new Cell(text, links.get(column), List.of(), true)));
            return new Row(number, cells, null);
        }

        /** 테스트용 */
        Row with(List<Row> lines) {
            return new Row(number, cells, lines);
        }

        String text(int column) {
            Cell cell = cells.get(column);
            return cell == null ? "" : SheetEventConverter.clean(cell.text());
        }

        @Nullable String link(int column) {
            if (column == TITLE && prices != null) {
                return link(INSTAGRAM) == null ? text(INSTAGRAM) : link(INSTAGRAM);
            }
            Cell cell = cells.get(column);
            if (cell == null || cell.link() != null) {
                return cell == null ? null : cell.link();
            }
            return cell.runs().stream().map(Run::url).filter(Objects::nonNull).findFirst().orElse(null);
        }

        /** 빈 줄을 뺀 줄마다. 링크가 줄마다 다를 수 있다 */
        List<Line> lines(int column) {
            Cell cell = cells.get(column);
            List<Line> lines = new ArrayList<>();
            int start = 0;
            for (String line : cell == null ? new String[0] : cell.text().split("\n", -1)) {
                int end = start + line.length();
                String url = cell.link();
                for (int i = 0; url == null && i < cell.runs().size(); i++) {
                    int until = i + 1 < cell.runs().size() ? cell.runs().get(i + 1).start() : Integer.MAX_VALUE;
                    if (cell.runs().get(i).start() < end && until > start) {
                        url = cell.runs().get(i).url();
                    }
                }
                String text = SheetEventConverter.clean(line);
                if (!text.isEmpty()) {
                    lines.add(new Line(text, url));
                }
                start = end + 1;
            }
            return lines;
        }

        String title() {
            return text(TITLE);
        }

        /** 등록 예정 · 등록 완료 · 최신화 필요 */
        boolean target() {
            return text(JUDGMENT).equals(PLANNED) || text(JUDGMENT).equals(DONE) || stale();
        }

        boolean stale() {
            return text(JUDGMENT).equals(STALE);
        }

        boolean written() {
            return text(JUDGMENT).equals(DONE) && !text(REGISTERED).isEmpty();
        }
    }

    /** @param strays 행사 ID가 행사 탭에 없는 가격 줄 */
    record Read(List<Row> rows, List<Row> strays) {
    }

    /** 불러오기: 구분 · 장소 · 메모 칸은 구글에 달라고 하지 않는다 */
    Read read() {
        Layout layout = layout();
        return withPrices(layout, rows(layout, google.readSheet(layout.ranges(skipped(layout)), READ_FIELDS), false));
    }

    private static Set<Integer> skipped(Layout layout) {
        return layout == ONE_TAB ? Set.of(1, 8, MEMO) : Set.of(MEMO);
    }

    private Layout layout() {
        return google.tabs().containsAll(List.of(TWO_TABS.tab(), PRICE_TAB)) ? TWO_TABS : ONE_TAB;
    }

    private Read withPrices(Layout layout, List<Row> rows) {
        if (layout == ONE_TAB) {
            return new Read(rows, List.of());
        }
        Map<String, List<Row>> prices = rows(PRICES, google.readSheet(PRICES.ranges(Set.of()), READ_FIELDS), true).stream()
                .collect(Collectors.groupingBy(p -> p.text(0)));
        Map<String, Long> count = rows.stream().collect(Collectors.groupingBy(r -> r.text(ID), Collectors.counting()));
        List<Row> joined = rows.stream().map(r -> {
            if (count.get(r.text(ID)) > 1) {
                r.cells().put(SAME_ID, new Cell(r.text(ID), null, List.of(), true));
            }
            return r.with(prices.getOrDefault(r.text(ID), List.of()));
        }).toList();
        return new Read(joined, prices.entrySet().stream().filter(e -> !count.containsKey(e.getKey()))
                .flatMap(e -> e.getValue().stream()).sorted(Comparator.comparingInt(Row::number)).toList());
    }

    /** 적기 바로 앞에 새로 읽은 시트 */
    record Snapshot(int sheetId, Layout layout, List<Row> rows) {
    }

    /** 메모까지. 이 값은 밖으로 내보내지 않는다 */
    Snapshot readToWrite() {
        Layout layout = layout();
        JsonNode sheet = google.readSheet(layout.ranges(layout == ONE_TAB ? UNUSED : Set.of()),
                "formattedValue,hyperlink,userEnteredValue,textFormatRuns,chipRuns");
        return new Snapshot(sheet.path("properties").path("sheetId").asInt(0), layout,
                withPrices(layout, rows(layout, sheet, true)).rows());
    }

    private static List<Row> rows(Layout layout, JsonNode sheet, boolean memo) {
        Map<Integer, Map<Integer, Cell>> grid = new TreeMap<>();
        for (JsonNode part : sheet.path("data")) {
            int number = part.path("startRow").asInt(0) + 1;
            for (JsonNode row : part.path("rowData")) {
                int column = part.path("startColumn").asInt(0);
                for (JsonNode cell : row.path("values")) {
                    grid.computeIfAbsent(number, n -> new TreeMap<>())
                            .put(column < layout.keys().size() ? layout.keys().get(column) : -1, cell(cell));
                    column++;
                }
                number++;
            }
        }
        List<Row> rows = new ArrayList<>(grid.entrySet().stream().map(e -> new Row(e.getKey(), e.getValue(), null)).toList());
        Row header = rows.isEmpty() || rows.getFirst().number() != 1 ? new Row(1, Map.of(), null) : rows.removeFirst();
        for (int i = 0; i < layout.keys().size(); i++) {
            int key = layout.keys().get(i);
            if (!(layout == ONE_TAB && UNUSED.contains(key)) && (memo || key != MEMO)
                    && !header.text(key).equals(layout.header().get(i))) {
                throw new SceneException(ErrorCode.EVENT_SHEET_LAYOUT);
            }
        }
        if (layout == PRICES) {
            return rows.stream().filter(r -> !r.text(0).isEmpty() || !r.text(PRICE_NAME).isEmpty()).toList();
        }
        return rows.stream().filter(r -> !r.title().isEmpty() || r.target()).toList();
    }

    private static Cell cell(JsonNode cell) {
        JsonNode entered = cell.path("userEnteredValue");
        List<Run> runs = new ArrayList<>();
        for (JsonNode run : cell.path("textFormatRuns")) {
            JsonNode uri = run.path("format").path("link").path("uri");
            runs.add(new Run(run.path("startIndex").asInt(0), uri.isString() ? uri.asString() : null));
        }
        return new Cell(cell.path("formattedValue").asString(""),
                cell.hasNonNull("hyperlink") ? cell.path("hyperlink").asString() : null, runs,
                !cell.hasNonNull("hyperlink") && cell.path("textFormatRuns").isEmpty() && cell.path("chipRuns").isEmpty()
                        && (entered.isEmpty() || entered.hasNonNull("stringValue")));
    }

    /** 한 번에 보낼 고칠 칸들 */
    static final class Changes {

        private final int sheetId;
        private final Layout layout;
        private final List<Map<String, Object>> requests = new ArrayList<>();
        private final Map<Integer, String> titles = new TreeMap<>();

        Changes(Snapshot now) {
            this.sheetId = now.sheetId();
            this.layout = now.layout();
        }

        int rowCount() {
            return titles.size();
        }

        /** 앱에 있는 행사: 등록 완료 · 등록 일시(이미 올린 행사면 비었을 때만) · 전에 적은 실패 이유 지우기. 메모를 못 고치면 거짓 */
        boolean registered(Row row, Instant at) {
            boolean done = row.text(JUDGMENT).equals(DONE);
            if (!done) {
                put(row, JUDGMENT, Map.of("stringValue", DONE), null);
            }
            // 내렸다가 다시 넣는 행에는 전에 넣은 때가 남아 있다
            if (row.text(JUDGMENT).equals(PLANNED) || row.text(REGISTERED).isEmpty()) {
                LocalDateTime local = LocalDateTime.ofInstant(at, SceneTime.ZONE);
                double serial = Duration.between(SHEET_EPOCH.atStartOfDay(), local).toMinutes() / (24d * 60);
                put(row, REGISTERED, Map.of("numberValue", serial), "yyyy-mm-dd h:mm");
            }
            return memo(row, null);
        }

        /** 못 넣은 행사: 메모 끝에 이유 한 줄 (전 이유는 바꿔 쓴다). 메모를 못 고치면 거짓 */
        boolean failed(Row row, String reason) {
            return memo(row, FAILED + reason.replaceAll("\\s+", " ").strip());
        }

        /** 시트를 고쳐야 넣을 수 있는 새 행사를 판단 대기로. 이미 올린 행사의 판단은 그대로 둔다 */
        void waiting(Row row) {
            if (row.text(JUDGMENT).equals(PLANNED)) {
                put(row, JUDGMENT, Map.of("stringValue", WAITING), null);
            }
        }

        private boolean memo(Row row, @Nullable String line) {
            Cell cell = row.cells().get(MEMO);
            String before = cell == null ? "" : cell.text();
            List<String> lines = new ArrayList<>(Arrays.asList(before.split("\n", -1)));
            boolean had = lines.removeIf(l -> l.startsWith(FAILED));
            if (line == null && !had) {
                return true;
            }
            if (cell != null && !cell.plain()) {
                return false;
            }
            String kept = lines.stream().collect(Collectors.joining("\n"));
            String after = line == null ? kept : kept.isBlank() ? line : kept.stripTrailing() + "\n" + line;
            if (!after.equals(before)) {
                put(row, MEMO, after.isEmpty() ? Map.of() : Map.of("stringValue", after), null);
            }
            return true;
        }

        private void put(Row row, int column, Map<String, Object> value, @Nullable String datePattern) {
            // 빈 값은 칸 비우기
            Map<String, Object> cell = value.isEmpty() ? Map.of() : datePattern == null ? Map.of("userEnteredValue", value)
                    : Map.of("userEnteredValue", value, "userEnteredFormat",
                            Map.of("numberFormat", Map.of("type", "DATE_TIME", "pattern", datePattern)));
            requests.add(Map.of("updateCells", Map.of(
                    "start", Map.of("sheetId", sheetId, "rowIndex", row.number() - 1,
                            "columnIndex", layout.keys().indexOf(column)),
                    "rows", List.of(Map.of("values", List.of(cell))),
                    "fields", datePattern == null ? "userEnteredValue" : "userEnteredValue,userEnteredFormat.numberFormat")));
            titles.put(row.number(), row.title());
        }
    }

    /**
     * 요청 하나로 적고, 적은 줄의 행사명을 다시 읽는다.
     *
     * @return 그사이 줄이 밀려 다른 행사에 적혔을 수 있는 행 번호
     */
    List<Integer> write(Changes changes) {
        if (changes.requests.isEmpty()) {
            return List.of();
        }
        google.updateSheet(changes.requests);
        int title = changes.layout.keys().indexOf(TITLE);
        Map<Integer, String> now = new TreeMap<>();
        for (JsonNode part : google.readSheet(List.of(changes.layout.range(title, title)), "formattedValue").path("data")) {
            int number = part.path("startRow").asInt(0) + 1;
            for (JsonNode row : part.path("rowData")) {
                now.put(number++, SheetEventConverter.clean(row.path("values").path(0).path("formattedValue").asString("")));
            }
        }
        return changes.titles.entrySet().stream().filter(e -> !e.getValue().equals(now.getOrDefault(e.getKey(), "")))
                .map(Map.Entry::getKey).toList();
    }
}
