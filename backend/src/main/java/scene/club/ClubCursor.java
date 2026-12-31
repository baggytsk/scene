package scene.club;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;

/**
 * 동아리 찾기의 다음 페이지 커서. 앱에는 불투명한 문자열이고 그대로 돌려받기만 한다.
 * 안은 첫 페이지를 읽은 시각 · 마지막 항목의 활동 시각(마이크로초) · 공개 ID · 올장르 묶음인지를 이은 33바이트와 서명 16바이트다.
 * 첫 페이지의 시각까지만 활동을 세므로, 넘기는 사이 새 활동이 있어도 순서가 그대로다. 그 사이 글을 지우면 활동 시각이 내려가 다시 나올 수 있다.
 * 서명이 없으면 시각을 바꿔 보내며 지난 활동 시각을 하나씩 알아낼 수 있다.
 */
sealed interface ClubCursor {

    record ByActivity(Instant asOf, boolean byAllGenres, Instant lastActiveAt, UUID last) implements ClubCursor {

        String encode(SecretKey key) {
            byte[] body = ByteBuffer.allocate(BODY).putLong(micros(asOf)).putLong(micros(lastActiveAt))
                    .putLong(last.getMostSignificantBits()).putLong(last.getLeastSignificantBits())
                    .put((byte) (byAllGenres ? 1 : 0)).array();
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(ByteBuffer.allocate(BODY + SIGNATURE).put(body).put(sign(body, key)).array());
        }
    }

    /** 만든 순서로 넘기던 앞 서버의 커서(공개 ID 16바이트). 배포하는 사이 넘기던 사람은 그 순서로 끝까지 본다 */
    record ByCreation(UUID last) implements ClubCursor {

        String encode() {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(ByteBuffer.allocate(16)
                    .putLong(last.getMostSignificantBits()).putLong(last.getLeastSignificantBits()).array());
        }
    }

    int BODY = 33;
    int SIGNATURE = 16;

    /** 잘못됐거나 서명이 맞지 않는 커서는 400 VALIDATION_FAILED */
    static ClubCursor decode(String cursor, SecretKey key) {
        byte[] bytes;
        try {
            bytes = Base64.getUrlDecoder().decode(cursor);
        } catch (IllegalArgumentException e) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        return switch (bytes.length) {
            case 16 -> new ByCreation(new UUID(buffer.getLong(), buffer.getLong()));
            case BODY + SIGNATURE -> {
                byte[] signature = Arrays.copyOfRange(bytes, BODY, bytes.length);
                if (!MessageDigest.isEqual(signature, sign(Arrays.copyOf(bytes, BODY), key))) {
                    throw new SceneException(ErrorCode.VALIDATION_FAILED);
                }
                Instant asOf = instant(buffer.getLong());
                Instant lastActiveAt = instant(buffer.getLong());
                UUID last = new UUID(buffer.getLong(), buffer.getLong());
                yield new ByActivity(asOf, buffer.get() == 1, lastActiveAt, last);
            }
            default -> throw new SceneException(ErrorCode.VALIDATION_FAILED);
        };
    }

    /** 토큰 서명 키를 함께 쓴다. 앞에 붙인 말이 토큰의 서명과 섞이지 않게 한다 */
    private static byte[] sign(byte[] body, SecretKey key) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            mac.update("club-cursor:".getBytes(StandardCharsets.US_ASCII));
            return Arrays.copyOf(mac.doFinal(body), SIGNATURE);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static long micros(Instant instant) {
        return ChronoUnit.MICROS.between(Instant.EPOCH, instant);
    }

    private static Instant instant(long micros) {
        return Instant.EPOCH.plus(micros, ChronoUnit.MICROS);
    }
}
