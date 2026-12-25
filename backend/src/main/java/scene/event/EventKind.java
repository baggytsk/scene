package scene.event;

import java.util.List;

/** 행사 형태 (FN-26). 한 행사가 여럿일 수 있다. DB CHECK와 같은 목록, 적힌 순서로 보인다 */
public enum EventKind {
    BATTLE("배틀", OldEventKind.BATTLE),
    /** 경연 */
    COMPETITION("경연", OldEventKind.BATTLE),
    SHOWCASE("쇼케이스", OldEventKind.PERFORMANCE),
    /** 정기공연 */
    REGULAR_SHOW("정기공연", OldEventKind.PERFORMANCE),
    PARTY("파티", OldEventKind.PARTY),
    /** 세션 */
    MEETUP("세션", OldEventKind.MEETUP),
    /** 여러 주 이어지는 수업. 일시는 첫 수업 날 */
    CLASS("클래스", OldEventKind.CLASS),
    WORKSHOP("워크샵", OldEventKind.WORKSHOP);

    private final String label;
    private final OldEventKind old;

    EventKind(String label, OldEventKind old) {
        this.label = label;
        this.old = old;
    }

    /** 화면 이름 (앱의 이름표와 같은 글자). 검색과 공유 페이지가 쓴다 */
    public String label() {
        return label;
    }

    /** 업데이트하지 않은 앱에 보일 형태 */
    static OldEventKind old(List<EventKind> kinds) {
        return kinds.getFirst().old;
    }

    /** 첫날만 적는 행사 ('1월 4일부터'). 배틀에 딸린 클래스는 그날 끝난다 */
    public static boolean ongoing(List<EventKind> kinds) {
        return kinds.equals(List.of(CLASS));
    }
}
