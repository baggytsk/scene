package scene.event;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OneDayClassTest {

    private static final List<EventKind> CLASS = List.of(EventKind.CLASS);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 27);

    @ParameterizedTest
    @ValueSource(strings = {"- 원데이 가능 합니다 신청 문의 DM", "- 분할 신청 및 원데이 가능합니다", "- 회차별 신청 · 원데이 신청 가능",
            "[시간] 총 3회 (1회 수업 가능)", "원데이 쿠폰은 불가능. 원데이 신청은 가능", "원데이도 가능하지만 자리가 적어요",
            "원데이 클래스로 신청 가능", "원데이 수강도 가능해요", "원데이 신청 가능 (선착순 마감)", "원데이 신청 가능, 정원이 차면 마감", "1회 수강도 가능"})
    void 된다고_적은_글(String text) {
        assertThat(offered(source(null), text)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"원데이 쿠폰은 불가능.", "원데이 불가, 정기 수강만 가능", "원데이 신청은 안 되고 월 수강만 가능",
            "원데이 가능 여부는 DM 문의", "원데이는 가능하지 않습니다", "원데이\n주차 가능", "원데이 클래스 문의는 DM", "11회 수업 가능",
            "1회 수업 불가능", "주차 가능",
            "원데이 클래스 주차 가능", "원데이 수업 촬영 가능", "원데이 쿠폰 사용 가능", "원데이 신청 가능하지만 지금은 마감",
            "원데이 신청 가능했으나 종료", "원데이 가능성은 낮아요", "원데이 신청 가능하면 알려 드려요", "원데이 신청 가능한 자리 없어요"})
    void 안_되거나_알_수_없는_글(String text) {
        assertThat(offered(source(null), text)).isFalse();
    }

    @Test
    void 가격_줄은_원데이라고_적혀_있으면_된다() {
        assertThat(offered(source(price("원데이 회차별", "40,000원")), null)).isTrue();
        assertThat(offered(source(price("1회", "3,000원")), null)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"40,000원 환불 불가", "40,000원, 신청 마감일 1/5", "40,000원 (선착순 마감)", "40,000원 (대관료 제외)", "40,000원 예약 없이"})
    void 가격_줄의_원데이와_상관없는_말은_막지_않는다(String amount) {
        assertThat(offered(source(price("원데이", amount)), null)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"불가", "없음", "없어요", "안 됩니다", "안 돼요", "못 들어요", "제외", "마감", "마감됐어요", "종료"})
    void 가격_줄에서_안_된다고_하면_아니다(String amount) {
        assertThat(offered(source(price("원데이", amount)), null)).isFalse();
    }

    @Test
    void 구경만_하거나_신청_시작_전이면_아니다() {
        String text = "원데이 신청 가능";
        assertThat(offered(source(null, List.of("신청 없음"), null), text)).isFalse();
        assertThat(offered(source(null, List.of("구글폼"), TODAY.plusDays(1)), text)).isFalse();
        assertThat(offered(source(null, List.of("구글폼"), TODAY), text)).isTrue();
    }

    @Test
    void 모은_수업만_본다() {
        String text = "원데이 가능";
        assertThat(offered(null, text)).isFalse();
        assertThat(OneDayClass.offered(List.of(EventKind.SHOWCASE, EventKind.CLASS), source(null), TODAY, text)).isFalse();
        assertThat(OneDayClass.offered(List.of(EventKind.CLASS, EventKind.WORKSHOP), source(null), TODAY, text)).isTrue();
    }

    private static CollectedDetails.CollectedPrice price(String label, String amount) {
        return new CollectedDetails.CollectedPrice("수강료", label, amount);
    }

    private static boolean offered(@Nullable CollectedSource source, @Nullable String text) {
        return OneDayClass.offered(CLASS, source, TODAY, text);
    }

    private static CollectedSource source(CollectedDetails.@Nullable CollectedPrice price) {
        return source(price, List.of("구글폼"), null);
    }

    private static CollectedSource source(CollectedDetails.@Nullable CollectedPrice price, List<String> applyVia,
            @Nullable LocalDate opensOn) {
        return new CollectedSource("가상 스튜디오", LocalDate.of(2026, 12, 1), null, TimeKnown.FULL,
                new CollectedDetails(null, null, null, null, null, price == null ? null : List.of(price),
                        null, applyVia, null, false, opensOn, null, null));
    }
}
