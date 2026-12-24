package scene.auth;

/** 로그인 세션을 끊은 이유 */
public enum RevokeReason {
    /** 본인이 로그아웃 */
    LOGOUT,
    /** 이미 쓴 Refresh 토큰이 다시 옴 (탈취 의심) */
    REUSE_DETECTED,
    /** 서명 키를 바꾸며 모든 세션을 끊음 (운영 절차) */
    KEY_ROTATED,
    /** 탈퇴 신청 (모든 기기) */
    WITHDRAWAL,
    /** 이용 정지 (모든 기기) */
    SUSPENSION
}
