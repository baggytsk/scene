package scene.common.security;

import java.util.UUID;

/**
 * Access 토큰 검증. 서명 · 만료만 본다 ("위조가 아니다"). "지금도 유효한가"(회원 상태 · 세션)는 DB로 본다.
 * 토큰은 회원 · 로그인 세션의 공개 ID만 싣는다 (내부 순번 ID는 싣지 않는다).
 */
public interface AccessTokenVerifier {

    Result verify(String token);

    sealed interface Result {
    }

    /** 서명이 맞고 만료 전 */
    record Valid(UUID userPublicId, UUID sessionPublicId) implements Result {
    }

    /** 서명은 맞지만 만료 → 앱은 refresh한다 */
    record Expired() implements Result {
    }

    /** 위조 · 형식 오류 → 앱은 다시 로그인한다 */
    record Invalid() implements Result {
    }
}
