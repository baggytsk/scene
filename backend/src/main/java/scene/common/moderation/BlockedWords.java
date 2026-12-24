package scene.common.moderation;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 올릴 수 없는 말이 들어 있는지 (App Store 1.2 '올라오기 전에 거르기'). 목록은 {@code resources/moderation}.
 * 돌려 쓴 말까지 쫓지 않는다: 그것은 신고가 맡는다. 띄어쓰기는 붙여 보지 않는다 ('그 새 끼니'가 걸린다).
 */
public final class BlockedWords {

    /** 글자 사이에 끼워 피하는 보이지 않는 글자 (이모지를 잇는 ZWJ도 여기서만 뺀다) */
    private static final Pattern INVISIBLE = Pattern.compile("[\\p{Cf}\\u115F\\u1160\\u3164\\uFFA0]");
    private static final Pattern LATIN = Pattern.compile("[a-z]+");

    private static final List<String> ALLOWED = read("allowed-words.txt");
    private static final Pattern BLOCKED = Pattern.compile(read("blocked-words.txt").stream()
            .map(word -> LATIN.matcher(word).matches() ? "(?<![a-z])" + word + "(?![a-z])" : Pattern.quote(word))
            .collect(Collectors.joining("|")));

    private BlockedWords() {
    }

    public static boolean foundIn(String text) {
        String folded = INVISIBLE.matcher(Normalizer.normalize(text, Normalizer.Form.NFKC)).replaceAll("")
                .toLowerCase(Locale.ROOT);
        for (String allowed : ALLOWED) {
            // 빼고 남은 앞뒤가 붙어 새 말이 되지 않게 빈칸으로
            folded = folded.replace(allowed, " ");
        }
        return BLOCKED.matcher(folded).find();
    }

    private static List<String> read(String file) {
        try (InputStream in = BlockedWords.class.getResourceAsStream("/moderation/" + file)) {
            if (in == null) {
                throw new IllegalStateException("금칙어 목록이 없음: " + file);
            }
            // 찾을 글과 같은 모양으로 맞춘다 (NFKC는 ㅅ 같은 낱자 모양을 바꾼다)
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .map(String::strip)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .map(line -> Normalizer.normalize(line, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
