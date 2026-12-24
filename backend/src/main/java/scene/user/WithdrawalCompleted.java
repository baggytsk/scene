package scene.user;

import java.time.Instant;

/**
 * 탈퇴를 마침 (신청 30일 뒤). 각 기능이 자기 표에서 <b>이 회원의</b> 개인 정보만 지운다. 되돌릴 수 없다.
 * 같은 트랜잭션에서 동기로 받는다 (하나라도 실패하면 이 회원은 통째로 되돌리고 다음 날 다시).
 *
 * @param deletePosts 글 · 댓글 · 지난 개인 행사도 지울지
 */
public record WithdrawalCompleted(long userId, boolean deletePosts, Instant at) {
}
