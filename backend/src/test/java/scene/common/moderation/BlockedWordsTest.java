package scene.common.moderation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BlockedWordsTest {

    @ParameterizedTest
    @ValueSource(strings = {"씨발", "아 시발 진짜", "ㅅㅂ", "ㅂㅅ아", "FUCK", "what the fuck!", "ＦＵＣＫ", "씨\u200B발", "병신",
            "온라인카지노 추천", "시발점에서 시발"})
    void 막는다(String text) {
        assertThat(BlockedWords.foundIn(text)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"변화의 시발점", "1956년 병신년", "그건 보지 마세요", "자지 않고 연습했다", "새끼손가락 부상", "그 새 끼니를 챙겼다",
            "유니섹스 티셔츠", "Scunthorpe", "bitches brew", "락킹 · 왁킹 · 걸스힙합 연습", "미친 듯이 췄다", "👨‍👩‍👧 가족 관람"})
    void 정상_문장은_통과한다(String text) {
        assertThat(BlockedWords.foundIn(text)).isFalse();
    }
}
