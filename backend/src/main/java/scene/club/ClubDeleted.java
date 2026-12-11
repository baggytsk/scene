package scene.club;

import java.time.Instant;

/** 동아리를 지움 (동아리 행은 이미 잠겨 있고 지운 표시가 들어갔다). 같은 트랜잭션에서 동기로 받는다 */
public record ClubDeleted(long clubId, long actorId, Instant at) {
}
