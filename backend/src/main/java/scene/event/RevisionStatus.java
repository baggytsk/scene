package scene.event;

/** 검수 회차 상태. WITHDRAWN = 처리 전에 닫힘 (수정본 되돌림 · 행사 취소 · 삭제) */
public enum RevisionStatus {
    REVIEW,
    APPROVED,
    REJECTED,
    WITHDRAWN
}
