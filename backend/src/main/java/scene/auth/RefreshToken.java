package scene.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/**
 * Refresh 토큰 {@code <세션 공개 ID>.<무작위 32바이트 base64url>}. JWT가 아니다 (서버만 읽는다).
 * 앞부분으로 세션을 찾으므로, 해시가 맞지 않는 옛 토큰이 와도 어느 세션인지 알고 끊을 수 있다.
 * DB에는 무작위 부분(디코드한 32바이트)의 SHA-256만 둔다.
 */
public record RefreshToken(UUID sessionPublicId, byte[] secret) {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int SECRET_BYTES = 32;
    /** 32바이트를 패딩 없이 base64url로 쓰면 43자 */
    private static final int SECRET_CHARS = 43;
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    public static RefreshToken generate(UUID sessionPublicId) {
        byte[] secret = new byte[SECRET_BYTES];
        RANDOM.nextBytes(secret);
        return new RefreshToken(sessionPublicId, secret);
    }

    /** 첫 토큰은 세션 ID가 DB에서 정해지기 전에 해시가 필요하다 */
    public static byte[] newSecret() {
        byte[] secret = new byte[SECRET_BYTES];
        RANDOM.nextBytes(secret);
        return secret;
    }

    /**
     * 형식이 틀리면 빈 값 (세션을 찾기 전에 거절, 아무것도 바꾸지 않는다).
     * 세션 부분은 정규형 UUID만, 무작위 부분은 정확히 43자 base64url이고 32바이트로 풀려야 한다.
     */
    public static Optional<RefreshToken> parse(String value) {
        int dot = value.indexOf('.');
        if (dot < 0 || value.length() - dot - 1 != SECRET_CHARS) {
            return Optional.empty();
        }
        String sessionPart = value.substring(0, dot);
        UUID sessionPublicId;
        try {
            sessionPublicId = UUID.fromString(sessionPart);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        // UUID.fromString은 "1-1-1-1-1" 같은 값도 받는다
        if (!sessionPublicId.toString().equals(sessionPart)) {
            return Optional.empty();
        }
        byte[] secret;
        try {
            secret = DECODER.decode(value.substring(dot + 1).getBytes(StandardCharsets.US_ASCII));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        if (secret.length != SECRET_BYTES) {
            return Optional.empty();
        }
        return Optional.of(new RefreshToken(sessionPublicId, secret));
    }

    public static byte[] hash(byte[] secret) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(secret);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public byte[] hash() {
        return hash(secret);
    }

    public String value() {
        return sessionPublicId + "." + ENCODER.encodeToString(secret);
    }

    @Override
    public String toString() {
        return "RefreshToken[" + sessionPublicId + "]";
    }
}
