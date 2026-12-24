package scene.user;

import java.time.Instant;

/**
 * 탈퇴를 신청함 (회원은 이미 탈퇴 대기). 바로 정리할 것(앞으로의 예약 · 행사 신청 · 개인 행사 · 세션)을 각 기능이
 * 같은 트랜잭션에서 동기로 정리한다. 완료 직전에도 한 번 더 온다: 두 번 받아도 결과가 같아야 한다.
 */
public record WithdrawalRequested(long userId, Instant at) {
}
