package scene.common.web;

import java.nio.ByteBuffer;
import java.util.Base64;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;

/**
 * 기록 목록의 다음 페이지 커서. 앱에는 불투명한 문자열이고 그대로 돌려받기만 한다.
 * 안은 마지막 항목의 내부 번호 8바이트를 base64url로 감싼 것이다 (동아리 찾기 커서와 같은 방식).
 */
public final class IdCursor {

    private IdCursor() {
    }

    public static String encode(long lastId) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(ByteBuffer.allocate(8).putLong(lastId).array());
    }

    /** 잘못된 커서는 400 VALIDATION_FAILED */
    public static long decode(String cursor) {
        byte[] bytes;
        try {
            bytes = Base64.getUrlDecoder().decode(cursor);
        } catch (IllegalArgumentException e) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        if (bytes.length != 8) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        return ByteBuffer.wrap(bytes).getLong();
    }
}
