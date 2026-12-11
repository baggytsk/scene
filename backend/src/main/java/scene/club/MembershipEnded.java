package scene.club;

import java.time.Instant;

/** 활동 부원이 나가거나 강퇴됨. 같은 트랜잭션에서 동기로 받는다 (받는 쪽이 실패하면 함께 되돌린다) */
public record MembershipEnded(long clubId, long userId, long actorId, Instant at) {
}
