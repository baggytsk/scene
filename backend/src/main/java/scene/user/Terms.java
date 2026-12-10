package scene.user;

import java.util.Collection;

/**
 * 동의받는 약관과 현재 버전 (FN-8). 약관 글이 바뀌면 여기 버전을 올려 배포한다.
 * 글은 서버가 갖지 않고 웹 공개 페이지 주소만 내려준다.
 */
public enum Terms {

    TERMS_OF_SERVICE("2026-12-01", "이용약관", "/terms/service"),
    PRIVACY_POLICY("2026-12-01", "개인정보처리방침", "/terms/privacy"),
    AGE_14("2026-12-01", "만 14세 이상입니다", "/terms/age");

    private final String version;
    private final String title;
    private final String path;

    Terms(String version, String title, String path) {
        this.version = version;
        this.title = title;
        this.path = path;
    }

    public String version() {
        return version;
    }

    public String title() {
        return title;
    }

    public String path() {
        return path;
    }

    /** 지금은 모두 필수 */
    public boolean required() {
        return true;
    }

    /** 보낸 동의가 필수 약관 전부를 현재 버전으로 담았나. 모르는 종류는 무시한다 */
    public static boolean allRequiredAgreed(Collection<Agreed> agreements) {
        for (Terms terms : values()) {
            if (terms.required() && agreements.stream()
                    .noneMatch(a -> terms.name().equals(a.type()) && terms.version.equals(a.version()))) {
                return false;
            }
        }
        return true;
    }

    /** 앱이 보낸 동의 한 줄 (종류 · 버전 문자열 그대로) */
    public record Agreed(String type, String version) {
    }
}
