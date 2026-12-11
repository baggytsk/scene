package scene.club;

/** 멤버십 이력에 남는 일 */
public enum MembershipAction {
    /** 동아리를 만든 소유자의 첫 기록 */
    CREATED,
    APPLIED,
    APPROVED,
    AUTO_JOINED,
    REJECTED,
    CANCELED,
    EXPIRED,
    LEFT,
    KICKED,
    ROLE_CHANGED,
    OWNER_TRANSFERRED,
    WITHDRAWN,
    /** 동아리 삭제. 원래 소유자를 남긴다 */
    CLUB_DELETED
}
