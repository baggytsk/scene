package scene.event;

/** 행사 형태 (FN-26). 화면 이름은 앱이 갖는다. DB CHECK와 같은 목록 */
public enum EventKind {
    WORKSHOP,
    BATTLE,
    JAM,
    PERFORMANCE,
    PARTY,
    MEETUP,
    /** 여러 주 이어지는 수업. 일시는 첫 수업 날 */
    CLASS,
    /** 공연을 목표로 모이는 수업. 일시는 첫 수업 날 */
    PROJECT;

    /** 첫날만 적는 형태 ('1월 4일부터') */
    public boolean ongoing() {
        return this == CLASS || this == PROJECT;
    }
}
