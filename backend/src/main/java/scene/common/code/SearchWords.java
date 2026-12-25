package scene.common.code;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;

/** 검색어를 낱말로 나누고, 낱말이 가리키는 코드(장르 · 지역 · 행사 형태)를 화면 이름으로 찾는다 (FN-39) */
public final class SearchWords {

    /** 이보다 많은 낱말은 보지 않는다 */
    private static final int MAX = 5;
    /** 한 글자는 이름표에서 찾지 않는다 ('대'가 대구 · 대전이 되지 않게) */
    private static final int MIN_LABEL = 2;

    private SearchWords() {
    }

    /** {@code text}는 앞뒤 공백을 정리한, 비어 있지 않은 글 */
    public static List<String> of(String text) {
        return Arrays.stream(text.split("\\s+")).limit(MAX).toList();
    }

    /** 화면 이름에 낱말이 든 코드를 쉼표로 이은 것 (SQL {@code string_to_array}에 넣는다). 없으면 빈 글 */
    public static <E extends Enum<E>> String codes(String word, E[] all, Function<E, String> label) {
        return join(matching(word, all, label));
    }

    /** 장르는 영문 이름으로도 찾는다 */
    public static String genres(String word) {
        return join(matchingGenres(word));
    }

    /** 행사의 장르: 올장르 행사는 어느 장르로 찾아도 함께 나온다 (탐색 필터와 같은 규칙) */
    public static String eventGenres(String word) {
        List<Genre> genres = new ArrayList<>(matchingGenres(word));
        if (!genres.isEmpty() && !genres.contains(Genre.ALL)) {
            genres.add(Genre.ALL);
        }
        return join(genres);
    }

    private static List<Genre> matchingGenres(String word) {
        List<Genre> english = Stream.of(Genre.values()).filter(g -> g.name().equalsIgnoreCase(word)).toList();
        return english.isEmpty() ? matching(word, Genre.values(), Genre::label) : english;
    }

    private static <E extends Enum<E>> List<E> matching(String word, E[] all, Function<E, String> label) {
        return word.codePointCount(0, word.length()) < MIN_LABEL ? List.of()
                : Stream.of(all).filter(e -> label.apply(e).contains(word)).toList();
    }

    private static String join(List<? extends Enum<?>> codes) {
        return String.join(",", codes.stream().map(Enum::name).toList());
    }
}
