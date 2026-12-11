package scene.common.error;

import java.util.Map;

/**
 * 기능 코드가 던지는 예외 하나. 상태 코드 · 문구는 {@link ErrorCode}가 안다.
 * 예: {@code throw new SceneException(ErrorCode.CLUB_NOT_FOUND)}
 */
public class SceneException extends RuntimeException {

    private final ErrorCode errorCode;
    private final Map<String, Object> properties;

    public SceneException(ErrorCode errorCode) {
        this(errorCode, Map.of());
    }

    /** 응답 본문에 확장 필드를 더한다 (예: 차단과 겹치는 예약 목록) */
    public SceneException(ErrorCode errorCode, Map<String, Object> properties) {
        super(errorCode.name());
        this.errorCode = errorCode;
        this.properties = Map.copyOf(properties);
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    public Map<String, Object> properties() {
        return properties;
    }
}
