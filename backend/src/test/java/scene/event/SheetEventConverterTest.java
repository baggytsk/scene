package scene.event;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import scene.common.code.Genre;
import scene.common.code.Region;

/** 시트 한 행 → 행사 칸. 행사는 모두 지어낸 것 */
class SheetEventConverterTest {

    private final Map<Integer, String> cells = new HashMap<>(Map.ofEntries(Map.entry(EventSheet.TITLE, "가상 배틀"),
            Map.entry(EventSheet.KIND, "쇼케이스, 배틀"), Map.entry(EventSheet.HOST, "가상 크루"),
            Map.entry(EventSheet.GENRE, "왁킹,아프로, 힙합"), Map.entry(EventSheet.WHEN, "2026년 12월 26일 (토) 19:00"),
            Map.entry(EventSheet.PRICE, "참가 | 1on1 | ₩10,000"), Map.entry(EventSheet.APPLY, "구글폼"),
            Map.entry(EventSheet.DEADLINE, "해당 없음"), Map.entry(EventSheet.CHECKED, "2026-12-24 17:17"),
            Map.entry(EventSheet.AREA, "서울 가상구"), Map.entry(EventSheet.PLACE_NAME, "가상홀"),
            Map.entry(EventSheet.ADDRESS, "서울 가상구 가상로 1"), Map.entry(EventSheet.APPLY_VIA, "구글폼, 현장 신청")));
    private final Map<Integer, String> links = new HashMap<>(Map.of(
            EventSheet.TITLE, "https://www.instagram.com/p/abc/?igsh=1&utm_source=x#top",
            EventSheet.HOST, "https://www.instagram.com/crew/?igsh=1",
            EventSheet.APPLY, "https://forms.example.com/a?b=1&utm_medium=y"));

    @Test
    void 한_행을_모두_옮긴다() {
        cells.put(EventSheet.DEADLINE, "2026/12/25");
        cells.put(EventSheet.EARLY_BIRD, "2026/12/20");
        cells.put(EventSheet.OPENS, "해당 없음");
        cells.put(EventSheet.VIEWING, "관람 가능");
        cells.put(EventSheet.ACCOUNT, "@crew.virtual");
        SheetEventConverter.Converted converted = convert();
        assertThat(converted.problems()).isEmpty();
        assertThat(converted.look()).isEmpty();
        EventController.EventBody event = converted.event();
        assertThat(event.kinds()).containsExactly(EventKind.BATTLE, EventKind.SHOWCASE);
        assertThat(event.genres()).containsExactly(Genre.HIPHOP, Genre.WAACKING, Genre.AFRO);
        assertThat(event.region()).isEqualTo(Region.SEOUL);
        assertThat(event.startsAt()).isEqualTo(Instant.parse("2026-12-26T10:00:00Z"));
        assertThat(event.externalClosesAt()).isEqualTo(Instant.parse("2026-12-25T14:59:00Z"));
        assertThat(event.onsiteAlso()).isTrue();
        assertThat(event.paid()).isTrue();
        assertThat(event.instagramUrl()).isEqualTo("https://www.instagram.com/p/abc/");
        assertThat(event.externalUrl()).isEqualTo("https://forms.example.com/a?b=1");
        assertThat(event.source().timeKnown()).isEqualTo(TimeKnown.START_ONLY);
        assertThat(event.source().checkedOn()).isEqualTo("2026-12-24");
        assertThat(event.source().priceNote()).isEqualTo("참가 1on1 10,000원");
        CollectedDetails details = event.source().details();
        assertThat(details.account()).isEqualTo("crew.virtual");
        assertThat(details.viewing()).isEqualTo(CollectedDetails.Viewing.YES);
        assertThat(details.hosts()).containsExactly(new CollectedDetails.CollectedHost("가상 크루", "https://www.instagram.com/crew/"));
        assertThat(details.earlyBirdOn()).isEqualTo("2026-12-20");
        assertThat(details.opensOn()).isNull();
        assertThat(details.closesNote()).isNull();

        cells.put(EventSheet.WHEN, "2026년 12월 26일 (토)");
        assertThat(convert().event().source().timeKnown()).isEqualTo(TimeKnown.DATE_ONLY);
    }

    @Test
    void 매주_요일과_마지막_수업일을_옮긴다() {
        cells.put(EventSheet.KIND, "클래스");
        cells.put(EventSheet.WEEKLY, "토, 화");
        assertThat(convert().event().weekly()).isEqualTo(new WeeklyClass(List.of(DayOfWeek.TUESDAY, DayOfWeek.SATURDAY), null));
        assertThat(convert().look()).containsExactly("마지막 수업일이 없어 첫 수업부터 12주 동안 보임");

        cells.put(EventSheet.WEEKLY, "매주 토요일 2027년 1월 30일 (토)까지");
        cells.put(EventSheet.DEADLINE, "2027/01/10");
        SheetEventConverter.Converted converted = convert();
        assertThat(converted.look()).isEmpty();
        assertThat(converted.event().weekly()).isEqualTo(new WeeklyClass(List.of(DayOfWeek.SATURDAY), LocalDate.of(2027, 1, 30)));
        assertThat(converted.event().externalClosesAt()).isEqualTo(Instant.parse("2027-01-10T14:59:00Z"));

        cells.put(EventSheet.WEEKLY, "토 2027/01/30까지");
        assertThat(convert().event().weekly().until()).isEqualTo("2027-01-30");

        cells.put(EventSheet.WEEKLY, "화");
        assertThat(convert().problems()).containsExactly("매주 요일에 첫 수업 날의 요일이 없음");
        cells.put(EventSheet.WEEKLY, "격주 토");
        assertThat(convert().problems()).containsExactly("매주 요일 격주 토");
        cells.put(EventSheet.WEEKLY, "해당 없음");
        assertThat(convert().event().weekly()).isNull();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"18,000원 | 18,000원", "₩8,000 | 8,000원", "30,000₩ | 30,000원", "5000₩ | 5,000원",
            "10,000krw | 10,000원", "105,000 KRW | 105,000원", "25000 | 25,000원", "0원 | 무료", "무료 | 무료",
            "문의 필요 | 문의 필요", "10,000₩ 할인됩니다 | 10,000원 할인됩니다", "1인 5000원 | 1인 5,000원"})
    void 금액은_원으로_맞추고_글은_그대로_둔다(String sheet, String shown) {
        assertThat(SheetEventConverter.money(sheet)).isEqualTo(shown);
    }

    @Test
    void 가격_줄이_길면_옛_앱에는_앞부분만_보인다() {
        cells.put(EventSheet.PRICE, "참가 | | 무료\n관람 | 현장 | 해당 없음");
        EventController.EventBody free = convert().event();
        assertThat(free.source().details().prices()).containsExactly(new CollectedDetails.CollectedPrice("참가", null, "무료"));
        assertThat(free.paid()).isFalse();
        cells.put(EventSheet.PRICE, "참가 | 가상 배틀 한 종목 | 10,000원\n".repeat(8));
        assertThat(convert().event().source().priceNote()).endsWith(" 외").hasSizeLessThanOrEqualTo(100);
    }

    @Test
    void 해당_없음과_전화번호는_빼고_우리끼리_쓰는_말은_알린다() {
        cells.put(EventSheet.ELIGIBILITY, "[참가 자격]\n- 해당 없음");
        cells.put(EventSheet.INFO, "[주차]\n- 해당 없음\n[준비물]\n- 운동화\n[시간] 19:00~21:00");
        cells.put(EventSheet.CONTACT, "@crew DM, 010-1234-5678");
        SheetEventConverter.Converted converted = convert();
        assertThat(converted.event().eligibility()).isNull();
        assertThat(converted.event().notes()).isEqualTo("[준비물]\n- 운동화\n[시간] 19:00~21:00");
        assertThat(converted.event().source().details().contact()).doesNotContain("1234");
        assertThat(converted.look()).containsExactly("전화번호는 빼고 넣음");
        cells.remove(EventSheet.CONTACT);
        cells.put(EventSheet.RULE, "[룰] 45초 1무브 (원본 캡션 표기)");
        assertThat(convert().look()).singleElement().asString().startsWith("우리끼리 쓰는 말");
    }

    @Test
    void 라인업_이름표를_맞추고_순서대로_놓는다() {
        cells.put(EventSheet.LINEUP, "Special Guests: 가\nMC: 나\nDJS: 다\nPOPPING JUDGE: 라 (크루), 마\nJudge: 바\nPHOTO: 사\n월 17:00 아 선생님");
        assertThat(convert().event().lineup()).isEqualTo("JUDGE (POPPING): 라 (크루), 마\nJUDGE: 바\nDJ: 다\nMC: 나\n"
                + "GUEST SHOW: 가\nPHOTO: 사\n월 17:00 아 선생님");
    }

    @Test
    void 날짜가_아닌_마감은_글로_남기고_마감됐으면_닫는다() {
        cells.put(EventSheet.DEADLINE, "입금순 마감");
        assertThat(convert().event().source().details()).returns("입금순 마감", CollectedDetails::closesNote)
                .returns(false, CollectedDetails::closed);
        for (String closed : List.of("신청 마감", "마감", "인원 마감")) {
            cells.put(EventSheet.DEADLINE, closed);
            assertThat(convert().event().source().details().closed()).isTrue();
        }
        cells.put(EventSheet.DEADLINE, "인원 마감 (대기 신청 가능)");
        assertThat(convert().event().source().details().closed()).isFalse();
    }

    @Test
    void 신청_주소가_없으면_인스타로_보내고_있어야_할_글이면_알린다() {
        links.remove(EventSheet.APPLY);
        SheetEventConverter.Converted converted = convert();
        assertThat(converted.event().externalUrl()).isEqualTo("https://www.instagram.com/p/abc/");
        assertThat(converted.look()).containsExactly("신청 링크 칸에 주소가 없음: 구글폼");
        cells.put(EventSheet.APPLY, "신청 DM");
        assertThat(convert().look()).isEmpty();
        cells.put(EventSheet.APPLY_VIA, "현장 신청");
        assertThat(convert().event().applyMethod()).isEqualTo(ApplyMethod.ONSITE);
        cells.remove(EventSheet.APPLY_VIA);
        links.remove(EventSheet.TITLE);
        assertThat(convert().problems()).containsExactly("신청 주소도 인스타도 없음");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "4 | 배틀, 기타 | 유형 기타", "4 | '' | 유형 없음", "6 | K-POP | 장르 K-POP", "7 | 12월 26일 | 날짜",
            "7 | 2026년 13월 26일 (토) | 날짜", "7 | 2026년 12월 26일 (일) | 요일이 날짜와 다름",
            "7 | 2026년 12월 26일 (토) 29:00 | 시작 시각", "19 | 미국 어딘가 | 지역을 알 수 없음: 미국 어딘가", "20 | '' | 장소명 없음",
            "5 | '' | 주최 없음", "13 | 어제 | 마지막 확인 날짜", "10 | [대표] 참가 1만원 | 가격 줄 '[대표] 참가 1만원'",
            "17 | 아마도 | '관람 가능 칸은 관람 가능, 관람 불가, 문의 필요 중 하나: 아마도'", "28 | 내일 | 얼리버드 마감일 내일"})
    void 못_넣는_까닭을_알린다(int column, String value, String reason) {
        cells.put(column, value);
        SheetEventConverter.Converted converted = convert();
        assertThat(converted.event()).isNull();
        assertThat(converted.problems()).isEqualTo(List.of(reason));
    }

    private SheetEventConverter.Converted convert() {
        return SheetEventConverter.convert(EventSheet.Row.of(2, cells, links));
    }
}
