package scene.notification;

import org.jspecify.annotations.Nullable;

/** 알림 종류 (FN-6). 앱이 종류 + 대상으로 문구와 이동할 화면을 정한다. 기능마다 더한다.
 * 괄호 안은 회원이 끌 수 있는 종류, 끌 수 없으면 {@code null} */
public enum NotificationType {
    /** 소유자가 탈퇴했거나 서비스 관리자가 바꿔 동아리를 넘겨받음 → 새 소유자 */
    CLUB_OWNER_ASSIGNED(null),
    /** 서비스 관리자가 소유자를 바꿈 → 이전 소유자 · 다른 운영진 */
    CLUB_OWNER_CHANGED(null),
    /** 정지된 소유자가 탈퇴를 신청함: 소유자를 바꿔야 함 → 서비스 관리자 */
    CLUB_OWNER_WITHDRAWING(null),
    /** 가입 신청이 들어옴 → 부원 · 역할 관리 권한자 */
    CLUB_APPLIED(null),
    /** 가입 승인 → 신청자 */
    CLUB_APPROVED(null),
    /** 가입 거절 → 신청자 */
    CLUB_REJECTED(null),
    /** 가입 신청이 30일 동안 처리되지 않아 끝남 → 신청자 */
    CLUB_EXPIRED(null),
    /** 운영진이 내 기수를 바꿈 → 그 부원 */
    CLUB_COHORT_CHANGED(null),
    /** 동아리 이름이 바뀜 → 바꾼 사람 뺀 활동 부원 */
    CLUB_RENAMED(null),
    /** 승인이 필요한 예약 신청이 들어옴 → 예약 승인 권한자 */
    RESERVATION_REQUESTED(null),
    /** 바로 확정 공간에 예약이 들어옴 → 예약 승인 권한자 */
    RESERVATION_AUTO_CONFIRMED(null),
    /** 예약 확정(승인 · 대리 예약) → 담당자 */
    RESERVATION_CONFIRMED(NotificationCategory.RESERVATION),
    /** 예약 거절(직접 거절 · 다른 예약 확정 · 시작 지남) → 담당자 · 함께하는 사람 */
    RESERVATION_REJECTED(NotificationCategory.RESERVATION),
    /** 다른 사람이 예약을 취소함(담당자 · 권한자 · 차단 · 공간 삭제 · 담당자 나감) → 담당자 · 함께하는 사람 */
    RESERVATION_CANCELED(NotificationCategory.RESERVATION),
    /** 예약 담당자로 지정됨 → 새 담당자 */
    RESERVATION_ASSIGNED(NotificationCategory.RESERVATION),
    /** 확정 예약 시작 10분 전 → 담당자 · 함께하는 사람. 푸시로 알리는 것이 목적이라 읽음으로 만든다 */
    RESERVATION_STARTING(NotificationCategory.RESERVATION),
    /** 확정 예약 종료 10분 전 → 담당자 · 함께하는 사람. 읽음으로 만든다. 물품은 반납일 아침 → 빌린 사람 */
    RESERVATION_ENDING(NotificationCategory.RESERVATION),
    /** 물품이 반납일까지 돌아오지 않음 · 빌린 사람이 동아리를 나감 → 빌린 사람 · 예약 승인 권한자 */
    ITEM_OVERDUE(null),
    /** 정기 예약 담당자로 지정됨 → 새 담당자 */
    RECURRING_RESERVATION_ASSIGNED(NotificationCategory.RESERVATION),
    /** 정기 예약 요일 · 시각 · 끝일이 바뀜 → 담당자 */
    RECURRING_RESERVATION_CHANGED(NotificationCategory.RESERVATION),
    /** 정기 예약 남은 회차 취소 → 담당자 */
    RECURRING_RESERVATION_CANCELED(NotificationCategory.RESERVATION),
    /** 정기 예약 담당자가 나가 동아리 소유자에게 넘어감 → 예약 승인 권한자 */
    RECURRING_RESERVATION_OWNER_CHANGED(null),
    /** 공지가 올라옴 → 작성자 뺀 활동 부원 */
    NOTICE_POSTED(NotificationCategory.CLUB_NOTICE),
    /** 공지 일정이 새로 생기거나 바뀜 → 고친 사람 뺀 활동 부원 */
    NOTICE_SCHEDULE_CHANGED(NotificationCategory.CLUB_NOTICE),
    /** 내 글에 댓글 → 글 작성자 */
    POST_COMMENTED(NotificationCategory.COMMENT),
    /** 내 댓글에 답글 → 부모 댓글 작성자 */
    COMMENT_REPLIED(NotificationCategory.COMMENT),
    /** 다른 사람(공지 관리 권한자)이 내 글을 지움 → 글 작성자. 이동은 동아리 게시판 */
    POST_REMOVED(null),
    /** 행사 검수 요청 (새 행사 · 다시 내기 · 수정본) → 서비스 관리자 전원 (낸 사람 빼고) */
    EVENT_REVIEW_REQUESTED(null),
    /** 검수 승인 → 등록한 사람 · 낸 사람 */
    EVENT_APPROVED(null),
    /** 검수 반려 (사유) → 등록한 사람 · 낸 사람 */
    EVENT_REJECTED(null),
    /** 행사에 댓글 → 행사 관리자 (쓴 사람이 행사 관리자면 없음) */
    EVENT_COMMENTED(NotificationCategory.COMMENT),
    /** 행사 댓글에 답글 → 부모 댓글 작성자 */
    EVENT_COMMENT_REPLIED(NotificationCategory.COMMENT),
    /** 유료 신청을 본인이 취소함 (환불 대상) → 행사 관리자 (취소한 사람 빼고). 돈을 돌려줘야 하는 운영 일이라 끌 수 없다 */
    EVENT_APPLICATION_CANCELED(null),
    /** 행사 취소 → 신청 중인 사람 */
    EVENT_CANCELED(NotificationCategory.EVENT_NEWS),
    /** 행사 일시 · 장소가 바뀜 (수정본 승인 · 서비스 관리자 직접 수정) → 신청 중인 사람 */
    EVENT_CHANGED(NotificationCategory.EVENT_NEWS),
    /** 신고가 들어옴 (같은 대상에 기다리는 신고가 없을 때) → 서비스 관리자 */
    REPORT_RECEIVED(null),
    /** 신고를 처리하며 내용을 지움 → 작성자 */
    CONTENT_REMOVED(null),
    /** 중요 서비스 공지가 올라옴 → 활동 회원 전원 */
    SERVICE_NOTICE(null),
    /** 스크랩한 행사의 신청 마감이 24시간 안 → 마감 알림을 켠 사람 */
    EVENT_DEADLINE(NotificationCategory.SCRAP_DEADLINE);

    private final @Nullable NotificationCategory category;

    NotificationType(@Nullable NotificationCategory category) {
        this.category = category;
    }

    /** 회원이 끌 수 있는 종류. 비어 있으면 따로 끌 수 없다 (가입 결과 · 운영 · 신고 · 서비스 공지) */
    public @Nullable NotificationCategory category() {
        return category;
    }
}
