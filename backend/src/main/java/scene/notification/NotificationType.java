package scene.notification;

/** 알림 종류 (FN-6). 앱이 종류 + 대상으로 문구와 이동할 화면을 정한다. 기능마다 더한다 */
public enum NotificationType {
    /** 소유자가 탈퇴했거나 서비스 관리자가 바꿔 동아리를 넘겨받음 → 새 소유자 */
    CLUB_OWNER_ASSIGNED,
    /** 서비스 관리자가 소유자를 바꿈 → 이전 소유자 · 다른 운영진 */
    CLUB_OWNER_CHANGED,
    /** 정지된 소유자가 탈퇴를 신청함: 소유자를 바꿔야 함 → 서비스 관리자 */
    CLUB_OWNER_WITHDRAWING,
    /** 가입 신청이 들어옴 → 부원 · 역할 관리 권한자 */
    CLUB_APPLIED,
    /** 가입 승인 → 신청자 */
    CLUB_APPROVED,
    /** 가입 거절 → 신청자 */
    CLUB_REJECTED,
    /** 가입 신청이 30일 동안 처리되지 않아 끝남 → 신청자 */
    CLUB_EXPIRED,
    /** 운영진이 내 기수를 바꿈 → 그 부원 */
    CLUB_COHORT_CHANGED,
    /** 동아리 이름이 바뀜 → 바꾼 사람 뺀 활동 부원 */
    CLUB_RENAMED,
    /** 승인이 필요한 예약 신청이 들어옴 → 예약 승인 권한자 */
    RESERVATION_REQUESTED,
    /** 바로 확정 공간에 예약이 들어옴 → 예약 승인 권한자 */
    RESERVATION_AUTO_CONFIRMED,
    /** 예약 확정(승인 · 대리 예약) → 담당자 */
    RESERVATION_CONFIRMED,
    /** 예약 거절(직접 거절 · 다른 예약 확정 · 시작 지남) → 담당자 · 함께하는 사람 */
    RESERVATION_REJECTED,
    /** 다른 사람이 예약을 취소함(담당자 · 권한자 · 차단 · 공간 삭제 · 담당자 나감) → 담당자 · 함께하는 사람 */
    RESERVATION_CANCELED,
    /** 예약 담당자로 지정됨 → 새 담당자 */
    RESERVATION_ASSIGNED,
    /** 확정 예약 시작 10분 전 → 담당자 · 함께하는 사람. 푸시로 알리는 것이 목적이라 읽음으로 만든다 */
    RESERVATION_STARTING,
    /** 확정 예약 종료 10분 전 → 담당자 · 함께하는 사람. 읽음으로 만든다. 물품은 반납일 아침 → 빌린 사람 */
    RESERVATION_ENDING,
    /** 물품이 반납일까지 돌아오지 않음 · 빌린 사람이 동아리를 나감 → 빌린 사람 · 예약 승인 권한자 */
    ITEM_OVERDUE,
    /** 정기 예약 담당자로 지정됨 → 새 담당자 */
    RECURRING_RESERVATION_ASSIGNED,
    /** 정기 예약 요일 · 시각 · 끝일이 바뀜 → 담당자 */
    RECURRING_RESERVATION_CHANGED,
    /** 정기 예약 남은 회차 취소 → 담당자 */
    RECURRING_RESERVATION_CANCELED,
    /** 정기 예약 담당자가 나가 동아리 소유자에게 넘어감 → 예약 승인 권한자 */
    RECURRING_RESERVATION_OWNER_CHANGED,
    /** 공지가 올라옴 → 작성자 뺀 활동 부원 */
    NOTICE_POSTED,
    /** 공지 일정이 새로 생기거나 바뀜 → 고친 사람 뺀 활동 부원 */
    NOTICE_SCHEDULE_CHANGED,
    /** 내 글에 댓글 → 글 작성자 */
    POST_COMMENTED,
    /** 내 댓글에 답글 → 부모 댓글 작성자 */
    COMMENT_REPLIED,
    /** 다른 사람(공지 관리 권한자)이 내 글을 지움 → 글 작성자. 이동은 동아리 게시판 */
    POST_REMOVED,
    /** 행사 검수 요청 (새 행사 · 다시 내기 · 수정본) → 서비스 관리자 전원 (낸 사람 빼고) */
    EVENT_REVIEW_REQUESTED,
    /** 검수 승인 → 등록한 사람 · 낸 사람 */
    EVENT_APPROVED,
    /** 검수 반려 (사유) → 등록한 사람 · 낸 사람 */
    EVENT_REJECTED,
    /** 행사에 댓글 → 행사 관리자 (쓴 사람이 행사 관리자면 없음) */
    EVENT_COMMENTED,
    /** 행사 댓글에 답글 → 부모 댓글 작성자 */
    EVENT_COMMENT_REPLIED,
    /** 유료 신청을 본인이 취소함 (환불 대상) → 행사 관리자 (취소한 사람 빼고) */
    EVENT_APPLICATION_CANCELED,
    /** 행사 취소 → 신청 중인 사람 */
    EVENT_CANCELED,
    /** 행사 일시 · 장소가 바뀜 (수정본 승인 · 서비스 관리자 직접 수정) → 신청 중인 사람 */
    EVENT_CHANGED,
    /** 신고가 들어옴 (같은 대상에 기다리는 신고가 없을 때) → 서비스 관리자 */
    REPORT_RECEIVED,
    /** 신고를 처리하며 내용을 지움 → 작성자 */
    CONTENT_REMOVED,
    /** 중요 서비스 공지가 올라옴 → 활동 회원 전원 */
    SERVICE_NOTICE
}
