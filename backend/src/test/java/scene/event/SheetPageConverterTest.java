package scene.event;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import scene.event.CollectedDetails.CollectedPrice;
import scene.event.CollectedDetails.Qualify;
import scene.event.CollectedDetails.SaleState;

/** '행사' 탭 한 행과 '가격' 탭 줄 → 행사 칸. 행사는 모두 지어낸 것 */
class SheetPageConverterTest {

    private final Map<Integer, String> cells = new HashMap<>(Map.ofEntries(Map.entry(EventSheet.ID, "E1"),
            Map.entry(EventSheet.TITLE, "가상 배틀"), Map.entry(EventSheet.KIND, "쇼케이스, 배틀"), Map.entry(EventSheet.GENRE, "왁킹"),
            Map.entry(EventSheet.WHEN, "2027-01-03"), Map.entry(EventSheet.START, "14:00"), Map.entry(EventSheet.END, "18:10"),
            Map.entry(EventSheet.AREA, "서울 가상구"), Map.entry(EventSheet.PLACE_NAME, "가상홀"), Map.entry(EventSheet.ADDRESS, "없음"),
            Map.entry(EventSheet.ELIGIBILITY, "없음"), Map.entry(EventSheet.QUALIFY, "없음"), Map.entry(EventSheet.HOST, "가상 크루 @crew.v\n@solo_v"),
            Map.entry(EventSheet.INSTAGRAM, "https://www.instagram.com/p/abc/?igsh=1"), Map.entry(EventSheet.CHECKED, "2027-01-01")));
    private final List<EventSheet.Row> prices = new ArrayList<>();

    @Test
    void 대표_유형과_끝_시각과_주최_계정을_옮긴다() {
        price("참가", "참가", "30,000", "", "", "", "", "구글폼", "https://forms.example.com/a");
        EventController.EventBody event = event();
        assertThat(event.kinds()).containsExactly(EventKind.BATTLE, EventKind.SHOWCASE);
        assertThat(page(event).mainKind()).isEqualTo(EventKind.SHOWCASE);
        assertThat(page(event).qualify()).containsExactly(Qualify.NONE);
        assertThat(event.eligibility()).isNull();
        assertThat(event.endsAt()).isEqualTo(Instant.parse("2027-01-03T09:10:00Z"));
        assertThat(event.source().timeKnown()).isEqualTo(TimeKnown.FULL);
        assertThat(event.source().hostName()).isEqualTo("가상 크루, @solo_v");
        assertThat(event.source().details().hosts().getLast().url()).isEqualTo("https://www.instagram.com/solo_v/");
        assertThat(event.instagramUrl()).isEqualTo("https://www.instagram.com/p/abc/");
        assertThat(event.externalUrl()).isEqualTo("https://forms.example.com/a");

        // 자정을 넘기는 파티, 끝을 모르는 행사
        cells.put(EventSheet.END, "02:00");
        assertThat(event().endsAt()).isEqualTo(Instant.parse("2027-01-03T17:00:00Z"));
        cells.put(EventSheet.END, "없음");
        assertThat(event().source().timeKnown()).isEqualTo(TimeKnown.START_ONLY);
    }

    @Test
    void 수업_날짜들은_매주_요일과_마지막_날이_되고_날짜도_그대로_남는다() {
        cells.put(EventSheet.KIND, "클래스");
        cells.put(EventSheet.WHEN, "2027-01-04, 2027-01-11, 2027-01-25");
        price("수강료", "원데이", "35000", "", "", "", "", "DM", "");
        EventController.EventBody event = event();
        assertThat(event.weekly()).isEqualTo(new WeeklyClass(List.of(DayOfWeek.MONDAY), LocalDate.of(2027, 1, 25)));
        assertThat(page(event).dates()).hasSize(3);
        assertThat(event.source().details().applyVia()).containsExactly("DM 신청");
        assertThat(event.externalUrl()).isEqualTo("https://www.instagram.com/p/abc/");

        cells.put(EventSheet.WHEN, "2027-01-11, 2027-01-04");
        assertThat(convert().problems()).containsExactly("날짜 순서 2027-01-04");
    }

    @Test
    void 줄마다_다른_마감을_행사_하나의_마감으로_모은다() {
        price("참가", "참가", "10000", "", "2026-12-31", "", "", "네이버폼", "https://forms.example.com/a");
        price("관람", "1부", "15000", "", "2027-01-02", "18:00", "", "네이버폼", "https://forms.example.com/b");
        price("관람", "현장 예매", "20000", "", "", "", "", "현장", "");
        price("뒷풀이", "뒷풀이", "없음", "", "", "", "", "구글폼", "https://forms.example.com/c");
        EventController.EventBody event = event();
        CollectedDetails details = event.source().details();
        assertThat(event.externalClosesAt()).isEqualTo(Instant.parse("2027-01-02T09:00:00Z"));
        assertThat(event.onsiteAlso()).isTrue();
        assertThat(details.viewing()).isEqualTo(CollectedDetails.Viewing.YES);
        assertThat(details.links()).extracting(CollectedDetails.CollectedLink::label).containsExactly("참가 네이버폼", "관람 네이버폼");
        assertThat(details.closed()).isFalse();
        assertThat(details.prices()).extracting(CollectedPrice::amount).containsExactly("10,000원", "15,000원", "20,000원", "가격 미공개");
        assertThat(details.prices().getFirst().label()).isNull();
    }

    @Test
    void 모두_매진이면_닫고_하나라도_마감을_모르면_마감일을_적지_않는다() {
        price("관람", "예매", "30000", "", "2026-12-31", "", "매진", "구글폼", "https://forms.example.com/a");
        price("관람", "현장 판매", "40000", "", "", "", "판매 안 함", "현장", "");
        EventController.EventBody event = event();
        assertThat(event.source().details().closed()).isTrue();
        assertThat(event.source().details().closesNote()).isEqualTo("전석 매진");
        assertThat(event.externalClosesAt()).isNull();
        assertThat(event.onsiteAlso()).isFalse();
        assertThat(event.source().details().prices().getLast().sale().state()).isEqualTo(SaleState.NOT_SOLD);

        price("관람", "2차", "35000", "", "", "", "", "구글폼", "https://forms.example.com/b");
        assertThat(event().source().details().closed()).isFalse();
        assertThat(event().externalUrl()).isEqualTo("https://forms.example.com/b");
    }

    @Test
    void 현장에서만_받거나_무료인_행사() {
        price("참가", "현장 참가", "0", "", "", "", "", "현장", "");
        EventController.EventBody event = event();
        assertThat(event.applyMethod()).isEqualTo(ApplyMethod.ONSITE);
        assertThat(event.externalUrl()).isNull();
        assertThat(event.paid()).isFalse();
    }

    @Test
    void 글은_나눠_두고_합친_글도_만든다() {
        cells.put(EventSheet.INTRO, "가상 소개입니다.\n문의 010-1234-5678");
        cells.put(EventSheet.TIMETABLE, "입장: 13:00\n예선: 14:00 - 15:00");
        cells.put(EventSheet.PRIZE, "1위: 상패");
        SheetEventConverter.Converted converted = convert();
        assertThat(converted.look()).contains("전화번호는 빼고 넣음", "가격 탭에 줄이 없음");
        assertThat(converted.event().description())
                .isEqualTo("[소개]\n가상 소개입니다.\n문의\n[타임테이블]\n입장: 13:00\n예선: 14:00 - 15:00\n[상금]\n1위: 상패");
        assertThat(page(converted.event()).timetable()).isEqualTo("입장: 13:00\n예선: 14:00 - 15:00");

        cells.remove(EventSheet.TIMETABLE);
        cells.remove(EventSheet.PRIZE);
        cells.put(EventSheet.INTRO, "가상 소개");
        assertThat(event().description()).isEqualTo("가상 소개");
    }

    @Test
    void 계좌번호와_틀린_칸은_까닭을_적어_막는다() {
        cells.put(EventSheet.INFO, "가상은행 1234-56-789012 로 입금");
        assertThat(convert().problems()).containsExactly("계좌번호로 보이는 숫자가 있음");
        cells.put(EventSheet.INFO, "환불은 2026-12-31까지");
        assertThat(convert().problems()).isEmpty();

        price("참가", "참가", "1000", "2027-01-02", "2027-01-01", "", "품절", "구글폼", "");
        cells.put(EventSheet.QUALIFY, "키");
        cells.put(EventSheet.SAME_ID, "E1");
        assertThat(convert().problems()).containsExactly("같은 행사 ID가 또 있음: E1", "자격 조건 키", "가격 탭 2행 판매 상태 품절",
                "가격 탭 2행 신청 시작일이 마감일보다 늦음");
    }

    @Test
    void 앱에서_고친_칸과_어긋나는_나눠_둔_칸은_비운다() {
        cells.put(EventSheet.RULE, "예선: 1분");
        price("참가", "참가", "1000", "", "2027-01-02", "", "", "구글폼", "https://forms.example.com/a");
        EventInput before = event().toInput();
        CollectedDetails details = before.source().details();
        assertThat(details.fitting(before, before)).isEqualTo(details);

        EventInput moved = before.with(before.fields(), Instant.parse("2027-01-01T14:59:00Z"));
        assertThat(details.fitting(before, moved).prices().getFirst().sale()).isNull();
        assertThat(details.fitting(before, moved).page().rule()).isEqualTo("예선: 1분");
    }

    @Test
    void 모르는_칸이_있는_저장값도_읽는다() {
        assertThat(CollectedDetails.read("{\"area\":\"서울\",\"closed\":false,\"later\":{\"a\":1}}").area()).isEqualTo("서울");
    }

    private void price(String group, String name, String amount, String opens, String closes, String at, String state, String via, String url) {
        prices.add(EventSheet.Row.of(prices.size() + 2, Map.ofEntries(Map.entry(0, "E1"), Map.entry(EventSheet.PRICE_GROUP, group),
                Map.entry(EventSheet.PRICE_NAME, name), Map.entry(EventSheet.PRICE_AMOUNT, amount), Map.entry(EventSheet.PRICE_OPENS, opens),
                Map.entry(EventSheet.PRICE_CLOSES, closes), Map.entry(EventSheet.PRICE_CLOSES_AT, at), Map.entry(EventSheet.PRICE_STATE, state),
                Map.entry(EventSheet.PRICE_VIA, via), Map.entry(EventSheet.PRICE_URL, url)), Map.of()));
    }

    private SheetEventConverter.Converted convert() {
        return SheetEventConverter.convert(EventSheet.Row.of(2, cells, Map.of()).with(prices));
    }

    private EventController.EventBody event() {
        SheetEventConverter.Converted converted = convert();
        assertThat(converted.problems()).isEmpty();
        return converted.event();
    }

    private static CollectedDetails.CollectedPage page(EventController.EventBody event) {
        return event.source().details().page();
    }
}
