package scene.notification;

/** 알림이 가리키는 것. 외래 키 없이 종류 + 내부 ID로 가리킨다 */
public record NotificationTarget(Kind kind, long id) {

    public enum Kind {
        CLUB
    }

    public static NotificationTarget club(long clubId) {
        return new NotificationTarget(Kind.CLUB, clubId);
    }
}
