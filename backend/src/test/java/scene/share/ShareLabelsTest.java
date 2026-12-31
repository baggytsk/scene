package scene.share;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class ShareLabelsTest {

    @Test
    void 자르기는_코드_포인트_기준이라_이모지가_갈리지_않는다() {
        assertThat(ShareLabels.cut("가나🔥다", 3)).isEqualTo("가나🔥…");
        assertThat(ShareLabels.cut("가나🔥", 3)).isEqualTo("가나🔥");
        assertThat(ShareLabels.cut("  ", 3)).isNull();
    }

    @Test
    void 날짜는_서울_기준() {
        // 2026-12-19 05:00Z = 서울 14:00 토요일
        assertThat(ShareLabels.dayTime(Instant.parse("2026-12-19T05:00:00Z"))).isEqualTo("12월 19일 토요일 14:00");
        assertThat(ShareLabels.day(Instant.parse("2026-12-18T15:30:00Z"))).isEqualTo("12월 19일 토요일");
        assertThat(ShareLabels.dayTime(Instant.parse("2026-12-18T14:59:00Z"))).isEqualTo("12월 18일 금요일 23:59");
        assertThat(ShareLabels.won(12000)).isEqualTo("12,000원");
        assertThat(ShareLabels.won(0)).isEqualTo("무료");
    }
}
