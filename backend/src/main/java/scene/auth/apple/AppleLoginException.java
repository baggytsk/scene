package scene.auth.apple;

/** 애플 ID 토큰을 받아 줄 수 없음. 사용자에게는 이유를 보이지 않고 로그에만 남긴다 (토큰은 메시지에 넣지 않는다) */
public class AppleLoginException extends RuntimeException {

    private final boolean unavailable;

    private AppleLoginException(String message, Throwable cause, boolean unavailable) {
        super(message, cause);
        this.unavailable = unavailable;
    }

    public static AppleLoginException rejected(String message, Throwable cause) {
        return new AppleLoginException(message, cause, false);
    }

    public static AppleLoginException unavailable(String message, Throwable cause) {
        return new AppleLoginException(message, cause, true);
    }

    /** 토큰 탓이 아니라 애플 공개 키를 읽지 못한 것 (잠시 뒤 다시 하면 된다) */
    public boolean unavailable() {
        return unavailable;
    }
}
