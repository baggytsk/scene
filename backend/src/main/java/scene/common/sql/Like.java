package scene.common.sql;

/** {@code LIKE} 패턴 만들기. 사용자가 보낸 {@code %} · {@code _} · {@code \}는 글자 그대로 찾는다 (PostgreSQL 기본 이스케이프 {@code \}) */
public final class Like {

    private Like() {
    }

    /** 부분 일치 패턴. 대소문자 무시는 부르는 쪽이 {@code lower(…)}로 */
    public static String contains(String text) {
        String escaped = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped + "%";
    }
}
