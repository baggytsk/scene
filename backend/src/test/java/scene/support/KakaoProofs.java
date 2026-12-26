package scene.support;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** 탈퇴 직전에 카카오로 다시 로그인한 앱의 일회용 코드. 카카오를 거치는 흐름은 KakaoLoginApiTest가 본다 */
public final class KakaoProofs {

    private static final String VERIFIER = "v".repeat(43);

    private KakaoProofs() {
    }

    /** 이 회원의 카카오 계정으로 확인한 증거. 로그인 수단이 없으면 카카오를 하나 만들어 준다 */
    public static String of(JdbcTemplate jdbc, long userId, Instant now) {
        jdbc.update("""
                INSERT INTO login_methods (user_id, provider, provider_user_id)
                SELECT ?, 'KAKAO', ? WHERE NOT EXISTS (SELECT 1 FROM login_methods WHERE user_id = ? AND provider = 'KAKAO')""",
                userId, "test-" + userId, userId);
        List<String> kakao = jdbc.queryForList(
                "SELECT provider_user_id FROM login_methods WHERE user_id = ? AND provider = 'KAKAO'", String.class, userId);
        return code(jdbc, "WITHDRAWAL", kakao.getFirst(), now);
    }

    /** {@code {"code":…,"codeVerifier":…}} */
    public static String code(JdbcTemplate jdbc, String purpose, String kakaoUserId, Instant now) {
        String code = UUID.randomUUID().toString().replace("-", "");
        jdbc.update("""
                INSERT INTO oauth_exchange_codes (code_hash, purpose, code_challenge, provider, provider_user_id, expires_at)
                VALUES (?, ?, ?, 'KAKAO', ?, ?)""",
                sha256(code), purpose, Base64.getUrlEncoder().withoutPadding().encodeToString(sha256(VERIFIER)), kakaoUserId,
                Timestamp.from(now.plusSeconds(60)));
        return "{\"code\":\"" + code + "\",\"codeVerifier\":\"" + VERIFIER + "\"}";
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
