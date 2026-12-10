package scene.club;

import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.UUID;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;

/**
 * 동아리 찾기의 다음 페이지 커서. 앱에는 불투명한 문자열이고 그대로 돌려받기만 한다.
 * 안은 마지막 항목의 공개 ID(UUIDv7, 만든 순서) 16바이트를 base64url로 감싼 것이다.
 */
final class ClubCursor {

    private ClubCursor() {
    }

    static String encode(UUID last) {
        ByteBuffer bytes = ByteBuffer.allocate(16).putLong(last.getMostSignificantBits())
                .putLong(last.getLeastSignificantBits());
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.array());
    }

    /** 잘못된 커서는 400 VALIDATION_FAILED */
    static UUID decode(String cursor) {
        byte[] bytes;
        try {
            bytes = Base64.getUrlDecoder().decode(cursor);
        } catch (IllegalArgumentException e) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        if (bytes.length != 16) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        return new UUID(buffer.getLong(), buffer.getLong());
    }
}
