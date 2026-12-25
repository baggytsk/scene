package scene.event;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * 파일의 줄과 이미 있는 행사를 짝짓는다. 모은 행사 → 회원이 올린 행사 → 전에 내린 행사 차례로, 확실한 것부터:
 * 행사명 + 서울 날짜 → 인스타 게시물 + 행사명(날짜가 바뀜) → 인스타 게시물(이름이 바뀜).
 *
 * <p>게시물 하나를 여러 행사가 함께 쓰기도 하므로(여러 회차), 이름이 바뀐 행사는 파일과 행사 양쪽에서 그 게시물을 쓰는 것이
 * 하나뿐일 때만 잇는다. 끝난 행사는 날짜 · 이름이 바뀌었다고 보지 않는다 (지난 회차와 새 회차).
 */
final class ImportMatcher {

    private static final Pattern POST = Pattern.compile("instagram\\.com/(?:[^/]+/)?(?:p|reel|tv)/([\\w-]+)",
            Pattern.CASE_INSENSITIVE);

    enum Pool {
        COLLECTED, MEMBER, TAKEN_DOWN
    }

    record Line(String title, LocalDate date, @Nullable String post) {

        Line {
            title = ImportMatcher.title(title);
            post = ImportMatcher.post(post);
        }
    }

    record Existing(long id, UUID publicId, Pool pool, boolean published, Line line, Instant startsAt, Instant endsAt,
            Instant createdAt) {
    }

    private ImportMatcher() {
    }

    /** 줄마다 짝 (없으면 null). {@code lines}의 null은 검사에 걸린 줄이라 건너뛴다 */
    static List<@Nullable Existing> match(List<@Nullable Line> lines, List<Existing> events, Instant now) {
        List<@Nullable Existing> result = new ArrayList<>();
        Map<String, Integer> linesOfPost = new HashMap<>();
        for (Line line : lines) {
            result.add(null);
            if (line != null && line.post() != null) {
                linesOfPost.merge(line.post(), 1, Integer::sum);
            }
        }
        Map<String, Integer> eventsOfPost = new HashMap<>();
        for (Existing event : events) {
            if (event.line().post() != null) {
                eventsOfPost.merge(event.line().post(), 1, Integer::sum);
            }
        }
        Set<Long> taken = new HashSet<>();
        for (Pool pool : Pool.values()) {
            List<Existing> candidates = events.stream().filter(e -> e.pool() == pool).toList();
            pass(lines, result, candidates, taken,
                    (l, e) -> l.title().equals(e.line().title()) && l.date().equals(e.line().date()));
            List<Existing> open = candidates.stream().filter(e -> e.endsAt().isAfter(now)).toList();
            pass(lines, result, open, taken,
                    (l, e) -> l.post() != null && l.post().equals(e.line().post()) && l.title().equals(e.line().title()));
            pass(lines, result, open, taken, (l, e) -> l.post() != null && l.post().equals(e.line().post())
                    && linesOfPost.get(l.post()) == 1 && eventsOfPost.get(l.post()) == 1);
        }
        return result;
    }

    /** 양쪽에서 서로 하나뿐인 짝만 잇는다 */
    private static void pass(List<@Nullable Line> lines, List<@Nullable Existing> result, List<Existing> events,
            Set<Long> taken, BiPredicate<Line, Existing> same) {
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            if (line == null || result.get(i) != null) {
                continue;
            }
            List<Existing> found = events.stream().filter(e -> !taken.contains(e.id()) && same.test(line, e)).toList();
            if (found.size() != 1) {
                continue;
            }
            Existing event = found.getFirst();
            int self = i;
            boolean alone = true;
            for (int j = 0; j < lines.size(); j++) {
                Line other = lines.get(j);
                alone &= j == self || other == null || result.get(j) != null || !same.test(other, event);
            }
            if (alone) {
                result.set(i, event);
                taken.add(event.id());
            }
        }
    }

    /** 띄어쓰기 · 대소문자는 보지 않는다 */
    static String title(String title) {
        return title.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    /** 인스타 게시물 번호. 게시물 주소가 아니면 null (프로필 주소로는 행사를 가릴 수 없다) */
    static @Nullable String post(@Nullable String url) {
        if (url == null) {
            return null;
        }
        Matcher m = POST.matcher(url);
        return m.find() ? m.group(1) : null;
    }
}
