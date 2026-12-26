package scene.notification;

/** 회원이 따로 끌 수 있는 알림의 종류. 꺼도 알림함에는 쌓이고 푸시만 가지 않는다 */
public enum NotificationCategory {
    /** 내가 신청한 행사의 변경 · 취소 */
    EVENT_NEWS(true),
    /** 동아리 공지와 공지 일정 */
    CLUB_NOTICE(true),
    /** 내 예약의 승인 · 거절 · 취소 · 담당 · 시작과 끝 */
    RESERVATION(true),
    /** 내 글과 댓글에 달린 댓글 · 답글 */
    COMMENT(true),
    /** 스크랩한 행사의 신청 마감. 켠 사람에게만 만든다 (꺼져 있으면 알림함에도 없다) */
    SCRAP_DEADLINE(false);

    private final boolean defaultEnabled;

    NotificationCategory(boolean defaultEnabled) {
        this.defaultEnabled = defaultEnabled;
    }

    /** 고른 적이 없는 회원 */
    public boolean defaultEnabled() {
        return defaultEnabled;
    }
}
