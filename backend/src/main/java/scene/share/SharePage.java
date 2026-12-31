package scene.share;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * 공유 페이지 템플릿이 받는 칸. 상세 응답 레코드를 그대로 넘기지 않는다 — 상세에 칸이 늘어도 HTML로 새지 않게
 * 보일 칸만 옮긴다.
 */
final class SharePage {

    private SharePage() {
    }

    /**
     * 페이지 공통: OG · 버튼.
     *
     * @param ogImage   절대 주소(http/https)일 때만. 상대 주소는 카톡이 무시한다
     * @param openApp   '앱에서 열기' (iOS 앱 주소 · Android intent 주소)
     * @param home      웹 앱 첫 화면 (웹 주소 설정이 없으면 비움)
     * @param primary   큰 버튼 (웹 주소 설정이 없으면 비움)
     * @param closed    누를 수 없는 큰 버튼 글 (모집하지 않는 동아리)
     * @param others    '앱에서 보기' 옆의 다른 길
     */
    record Meta(String title, String ogTitle, String ogDescription, @Nullable String ogImage, String url,
            String openApp, @Nullable String home, @Nullable Link primary, @Nullable String closed, List<Link> others,
            @Nullable String appStore, @Nullable String playStore) {
    }

    record Link(String label, String url) {
    }

    record Event(Meta meta, String title, String when, String place, String kind, List<String> genres, String host,
            String price, @Nullable String applyLine, @Nullable String description, List<String> posters,
            boolean canceled, boolean ended, @Nullable Source source) {
    }

    /**
     * 서비스가 정리한 행사의 출처.
     *
     * @param label   링크 글
     * @param contact 고침 · 내림 요청 메일 주소
     */
    record Source(@Nullable String url, String label, String checkedOn, String contact) {
    }

    record Club(Meta meta, String name, String line, List<String> genres, boolean recruiting, @Nullable String intro,
            @Nullable String cover, List<ClubEvent> events) {
    }

    record ClubEvent(String title, String day, String url) {
    }
}
