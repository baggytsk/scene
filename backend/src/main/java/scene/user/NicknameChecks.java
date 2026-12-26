package scene.user;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;

/**
 * 닉네임을 적는 동안 쓸 수 있는지 미리 본다. 자리를 잡아 두지 않으므로 마지막 판단은 저장할 때 유일 인덱스가 한다.
 * 다른 사람의 닉네임을 훑어보는 데 쓰지 못하게 한 사람이 1분에 {@value #PER_MINUTE}번까지. 서버 한 대라 메모리에 센다.
 */
@Service
public class NicknameChecks {

    static final int PER_MINUTE = 30;
    private static final Duration WINDOW = Duration.ofMinutes(1);

    private final UserRepository users;
    private final Clock clock;
    private final Map<String, Window> windows = new HashMap<>();

    NicknameChecks(UserRepository users, Clock clock) {
        this.users = users;
        this.clock = clock;
    }

    private record Window(Instant startedAt, int count) {
    }

    /** @param available 지금 아무도 쓰지 않는다 */
    public record NicknameCheck(boolean available) {
    }

    /**
     * @param who    세는 단위 (가입 중인 소셜 계정이나 회원)
     * @param userId 회원이면 자기 닉네임은 쓸 수 있는 것으로 본다
     */
    @Transactional(readOnly = true)
    public NicknameCheck check(String who, @Nullable Long userId, String nickname) {
        count(who);
        return new NicknameCheck(!(userId == null ? users.existsByNicknameIgnoringCase(nickname)
                : users.existsByNicknameIgnoringCaseExcept(nickname, userId)));
    }

    private synchronized void count(String who) {
        Instant now = clock.instant();
        windows.values().removeIf(w -> !now.isBefore(w.startedAt().plus(WINDOW)));
        Window window = windows.getOrDefault(who, new Window(now, 0));
        if (window.count() >= PER_MINUTE) {
            throw new SceneException(ErrorCode.TOO_MANY_REQUESTS);
        }
        windows.put(who, new Window(window.startedAt(), window.count() + 1));
    }
}
