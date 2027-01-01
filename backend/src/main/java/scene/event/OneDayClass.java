package scene.event;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

/**
 * 모은 수업을 하루만 신청할 수 있나. 시트에 따로 칸이 없어 옮겨 둔 가격과 글에서 읽는다.
 * 근거가 있을 때만 참이다. 헷갈리는 글은 거짓으로 둔다 (잘못 붙은 배지가 빠진 배지보다 나쁘다)
 */
final class OneDayClass {

    private static final List<EventKind> CLASS_KINDS = List.of(EventKind.CLASS, EventKind.WORKSHOP);
    private static final List<String> NO_APPLY = List.of(SheetEventConverter.NO_APPLY);
    private static final String ONE_DAY = "원데이";
    /** 안 된다는 말처럼 보이지만 원데이와 상관없는 말. '선착순 마감'은 아직 받는다는 뜻이다. 먼저 지우고 본다 */
    private static final Pattern UNRELATED = Pattern.compile(
            "(?:환불|취소|양도|교환|주차|촬영)(?:은|는|이|가)?\\s*불가(?:능)?|(?:선착순|입금순|조기)\\s*마감|마감\\s*(?:일|전|까지)"
                    + "|[가-힣]+(?:료|비)\\s*제외");
    private static final Pattern DENIED = Pattern.compile(
            "불가|없(?:음|어|습|다|고|는)|마감|종료|제외|않|어렵|안\\s*(?:됨|돼|되|된|됩|받)|못\\s*(?:하|해|합|들|받)");
    /** '불가능' · '가능성' · '가능 여부' · '가능하면'은 된다는 말이 아니다 */
    private static final String POSSIBLE = "(?<!불)가능(?!\\s*(?:성|여부|한지|할|하면|했))";
    private static final String PARTICLE = "(?:은|는|이|가|도|만|을|를|으로|로)?";
    /** 원데이와 '가능' 사이에는 신청하고 듣는 말만 온다. '원데이 클래스 주차 가능'은 주차 이야기다 */
    private static final Pattern OFFERED = Pattern.compile(ONE_DAY + PARTICLE
            + "(?:\\s*(?:클래스|수업|수강|신청|참여|참가|등록|예약)" + PARTICLE + ")*\\s*" + POSSIBLE
            + "|(?<!\\d)1회\\s*(?:수업|수강)" + PARTICLE + "\\s*" + POSSIBLE);
    /** 한 구절: 줄 · 쉼표 · 마침표 · 가운데점에서 끊는다 */
    private static final Pattern CLAUSE = Pattern.compile("[\\n,.!?·/]");

    private OneDayClass() {
    }

    /**
     * 구경만 하거나 신청이 아직 시작되지 않았으면 거짓. 신청 마감과 종료는 부르는 쪽이 본다
     *
     * @param today 서울 날짜
     * @param texts 안내와 시간처럼 시트에서 옮긴 글
     */
    static boolean offered(List<EventKind> kinds, @Nullable CollectedSource source, LocalDate today, @Nullable String... texts) {
        if (source == null || kinds.isEmpty() || !CLASS_KINDS.containsAll(kinds)) {
            return false;
        }
        CollectedDetails details = source.details();
        if (details != null && (NO_APPLY.equals(details.applyVia())
                || details.opensOn() != null && today.isBefore(details.opensOn()))) {
            return false;
        }
        return details != null && details.prices().stream().anyMatch(p -> sold(p, today))
                || Arrays.stream(texts).filter(Objects::nonNull).flatMap(CLAUSE::splitAsStream).anyMatch(OneDayClass::said);
    }

    private static boolean sold(CollectedDetails.CollectedPrice price, LocalDate today) {
        CollectedDetails.CollectedSale sale = price.sale();
        if (sale != null && (sale.state() != null || sale.closesOn() != null && today.isAfter(sale.closesOn())
                || sale.opensOn() != null && today.isBefore(sale.opensOn()))) {
            return false;
        }
        if (sale != null && sale.pickDate()) {
            return true;
        }
        String line = Stream.of(price.group(), price.label(), price.amount()).filter(Objects::nonNull)
                .reduce("", (a, b) -> a + " " + b);
        return line.contains(ONE_DAY) && !denied(line);
    }

    private static boolean said(String clause) {
        var offered = OFFERED.matcher(clause);
        return offered.find() && !denied(clause.substring(offered.start()));
    }

    private static boolean denied(String text) {
        return DENIED.matcher(UNRELATED.matcher(text).replaceAll(" ")).find();
    }
}
