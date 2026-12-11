package scene.notification;

/** 알림 종류 (FN-6). 앱이 종류 + 대상으로 문구와 이동할 화면을 정한다. 기능마다 더한다 */
public enum NotificationType {
    /** 가입 신청이 들어옴 → 부원 · 역할 관리 권한자 */
    CLUB_APPLIED,
    /** 가입 승인 → 신청자 */
    CLUB_APPROVED,
    /** 가입 거절 → 신청자 */
    CLUB_REJECTED,
    /** 가입 신청이 30일 동안 처리되지 않아 끝남 → 신청자 */
    CLUB_EXPIRED
}
