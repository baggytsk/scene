package scene.notification;

/** 알림이 가리키는 것. 외래 키 없이 종류 + 내부 ID로 가리킨다 */
public record NotificationTarget(Kind kind, long id) {

    public enum Kind {
        CLUB,
        RESERVATION,
        /** 정기 예약 */
        RECURRENCE,
        /** 게시판 글 */
        POST,
        /** 행사 검수 회차 (새 행사 · 수정본) */
        EVENT_REVIEW,
        /** 행사 (댓글 · 답글) */
        EVENT,
        /** 신고 */
        REPORT,
        /** 서비스 공지 */
        SERVICE_NOTICE
    }

    public static NotificationTarget club(long clubId) {
        return new NotificationTarget(Kind.CLUB, clubId);
    }

    public static NotificationTarget reservation(long reservationId) {
        return new NotificationTarget(Kind.RESERVATION, reservationId);
    }

    public static NotificationTarget post(long postId) {
        return new NotificationTarget(Kind.POST, postId);
    }

    public static NotificationTarget eventReview(long revisionId) {
        return new NotificationTarget(Kind.EVENT_REVIEW, revisionId);
    }

    public static NotificationTarget event(long eventId) {
        return new NotificationTarget(Kind.EVENT, eventId);
    }

    public static NotificationTarget report(long reportId) {
        return new NotificationTarget(Kind.REPORT, reportId);
    }

    public static NotificationTarget serviceNotice(long noticeId) {
        return new NotificationTarget(Kind.SERVICE_NOTICE, noticeId);
    }

    public static NotificationTarget recurringReservation(long recurrenceId) {
        return new NotificationTarget(Kind.RECURRENCE, recurrenceId);
    }
}
