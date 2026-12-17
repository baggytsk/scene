package scene.event;

/** 행사 상태. 검수 대기 · 반려는 행사 관리자와 서비스 관리자만 본다 */
public enum EventStatus {
    REVIEW,
    PUBLISHED,
    REJECTED,
    CANCELED
}
