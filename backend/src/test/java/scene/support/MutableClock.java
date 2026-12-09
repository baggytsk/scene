package scene.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.test.context.junit.jupiter.SpringExtension;

/**
 * 테스트 시계: 고정 시각에서 시작해 {@link #advance}로 옮긴다.
 * 테스트 컨텍스트는 캐시돼 여러 테스트가 같은 빈을 쓰므로 {@link Reset} 확장이 매 테스트 전에 기준 시각으로 되돌린다.
 * 기준 시각은 초 단위로 끊어 둔다 (JWT exp가 초 단위라 30분 경계 테스트가 흔들리지 않게).
 */
public final class MutableClock extends Clock {

    public static final Instant BASE = Instant.parse("2026-12-01T00:00:00Z");

    private volatile Instant now = BASE;

    public void advance(Duration duration) {
        now = now.plus(duration);
    }

    public void reset() {
        now = BASE;
    }

    @Override
    public Instant instant() {
        return now;
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        throw new UnsupportedOperationException();
    }

    /** {@code @ExtendWith(MutableClock.Reset.class)} */
    public static class Reset implements BeforeEachCallback {

        @Override
        public void beforeEach(ExtensionContext context) {
            SpringExtension.getApplicationContext(context).getBean(MutableClock.class).reset();
        }
    }
}
