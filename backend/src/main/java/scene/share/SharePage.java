package scene.share;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * 공유 페이지 템플릿이 받는 칸. 상세 응답 레코드를 그대로 넘기지 않는다 — 상세에 칸이 늘어도 HTML로 새지 않게
 * 보일 칸만 옮긴다.
 */
final class SharePage {

    /**
     * 링크 복사. 페이지의 유일한 자바스크립트이고 CSP는 이 글의 해시만 허용한다.
     * 버튼은 숨긴 채로 오고 스크립트가 돌 때만 보인다. 복사가 막힌 브라우저에서는 길게 눌러 복사할 주소를 보인다.
     */
    static final String COPY_SCRIPT = """
            (function () {
              var button = document.getElementById('copy');
              var status = document.getElementById('copied');
              if (!button || !status) return;
              var url = button.getAttribute('data-url');
              function done() { status.textContent = '링크를 복사했어요'; }
              function fallback() {
                var field = document.createElement('textarea');
                field.value = url;
                field.readOnly = true;
                field.className = 'offscreen';
                document.body.appendChild(field);
                field.select();
                field.setSelectionRange(0, url.length);
                var ok = false;
                try { ok = document.execCommand('copy'); } catch (e) { ok = false; }
                document.body.removeChild(field);
                button.focus();
                if (ok) done(); else status.textContent = '복사하지 못했어요. 주소를 길게 눌러 복사해 주세요: ' + url;
              }
              button.hidden = false;
              button.addEventListener('click', function () {
                status.textContent = '';
                if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(url).then(done, fallback);
                else fallback();
              });
            })();""";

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
     * @param inApp     다른 앱 안의 브라우저로 열었을 때의 안내 (아니면 비움)
     */
    record Meta(String title, String ogTitle, String ogDescription, @Nullable String ogImage, String url,
            String openApp, @Nullable String home, @Nullable Link primary, @Nullable String closed, List<Link> others,
            @Nullable String appStore, @Nullable String playStore, @Nullable InApp inApp) {

        /** 템플릿이 그대로 싣는다. 한 글자라도 다르면 CSP가 막는다 */
        public String script() {
            return COPY_SCRIPT;
        }
    }

    /**
     * 다른 앱 안의 브라우저.
     *
     * @param name 앱 이름
     * @param open 기본 브라우저로 여는 주소 (카카오톡만 있다. 없으면 메뉴에서 여는 법을 알린다)
     */
    record InApp(String name, @Nullable String open) {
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
