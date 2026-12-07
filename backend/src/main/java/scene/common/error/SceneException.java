package scene.common.error;

/**
 * 기능 코드가 던지는 예외 하나. 상태 코드 · 문구는 {@link ErrorCode}가 안다.
 * 예: {@code throw new SceneException(ErrorCode.CLUB_NOT_FOUND)}
 */
public class SceneException extends RuntimeException {

    private final ErrorCode errorCode;

    public SceneException(ErrorCode errorCode) {
        super(errorCode.name());
        this.errorCode = errorCode;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }
}
