package scene.event;

/** 모은 행사의 시각을 어디까지 아나. DB CHECK와 같은 목록 */
public enum TimeKnown {
    FULL,
    /** 끝을 모른다: 끝은 다음 날 0시로 둔다 (그날이 지나야 지난 행사) */
    START_ONLY,
    /** 날짜만 안다: 시작도 그날 0시로 둔다 */
    DATE_ONLY
}
