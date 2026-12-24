package scene.user;

import java.time.Instant;

/**
 * 이용을 정지함. 각 기능이 바로 정리할 것(세션 · 행사 신청 · 개인 행사)을 같은 트랜잭션에서 동기로 정리한다.
 *
 * @param permanent 영구 정지면 개인 행사도 취소한다. 7일 · 30일이면 신청자를 위해 그대로 둔다
 */
public record MemberSuspended(long userId, boolean permanent, Instant at) {
}
