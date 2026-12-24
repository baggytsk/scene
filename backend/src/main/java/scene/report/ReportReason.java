package scene.report;

/** 신고 사유 (정지 사유도 같은 것). 화면 문구는 앱이 정한다 */
public enum ReportReason {
    /** 스팸 · 홍보 */
    SPAM,
    /** 욕설 · 혐오 */
    ABUSE,
    /** 음란 */
    SEXUAL,
    /** 사칭 */
    IMPERSONATION,
    /** 개인정보 노출 */
    PRIVACY,
    /** 사기 */
    FRAUD,
    /** 기타 (설명 필수) */
    OTHER
}
