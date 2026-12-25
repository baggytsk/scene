package scene.event;

/** 하나만 고르던 때의 행사 형태. 업데이트하지 않은 앱(빌드 7까지)이 보내고 받는다 */
public enum OldEventKind {
    WORKSHOP,
    BATTLE,
    JAM,
    PERFORMANCE,
    PARTY,
    MEETUP,
    CLASS,
    PROJECT;

    EventKind now() {
        return switch (this) {
            case WORKSHOP -> EventKind.WORKSHOP;
            case BATTLE -> EventKind.BATTLE;
            case PERFORMANCE -> EventKind.SHOWCASE;
            case PARTY -> EventKind.PARTY;
            case JAM, MEETUP -> EventKind.MEETUP;
            case CLASS, PROJECT -> EventKind.CLASS;
        };
    }
}
