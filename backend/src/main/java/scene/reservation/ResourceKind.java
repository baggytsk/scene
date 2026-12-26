package scene.reservation;

import java.time.Duration;
import java.time.Instant;

/** 빌리는 것의 종류. 공간은 시각, 물품은 서울 날짜로 빌린다 */
public enum ResourceKind {
    SPACE(Duration.ZERO),
    /** 시작이 그날 0시라, 신청 · 승인 · 대기 취소는 시작일이 끝날 때까지 받는다 (서울은 서머타임이 없어 하루가 24시간) */
    ITEM(Duration.ofDays(1));

    private final Duration grace;

    ResourceKind(Duration grace) {
        this.grace = grace;
    }

    /** 시작이 이 시각보다 뒤인 대기만 아직 처리할 수 있다 */
    public Instant openAfter(Instant now) {
        return now.minus(grace);
    }
}
