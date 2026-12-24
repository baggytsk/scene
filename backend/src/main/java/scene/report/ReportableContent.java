package scene.report;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** 신고 대상 한 종류. 읽기 · 지우기는 그 내용을 가진 기능이 구현한다 */
public interface ReportableContent {

    ReportTargetType type();

    /** 신고하는 사람이 지금 볼 수 있는 대상의 내부 ID. {@code clubId}는 회원을 부원 목록에서 신고할 때만 온다 */
    Optional<Found> find(UUID targetId, long viewerId, @Nullable UUID clubId);

    /** 지금 내용. 지워졌으면 비어 있다. 신고 사본도 이것으로 만든다 (나중에 견줘 고쳐졌는지 본다) */
    Optional<Content> current(long id, @Nullable Long clubId);

    /** 지우기 전에 회원 행보다 먼저 잡아야 하는 행 (탈퇴 신청과 같은 방향: 동아리 → 소속 → 회원) */
    default void lockBeforeMember(long id) {
    }

    /** 관리자가 지운다. 이미 지워졌으면 아무것도 하지 않는다. 작성자 알림은 부르는 쪽이 보낸다 */
    void remove(long id, long adminId, Instant now);

    record Found(long id, @Nullable Long clubId) {
    }

    /** @param authorId 작성자 (동아리는 지금 소유자) */
    record Content(long authorId, String text, List<Long> photoIds) {

        /** 빈 칸은 빼고 줄마다 하나씩 */
        public static String lines(@Nullable String... values) {
            StringBuilder text = new StringBuilder();
            for (String value : values) {
                if (value != null && !value.isBlank()) {
                    text.append(text.isEmpty() ? "" : "\n").append(value);
                }
            }
            return text.toString();
        }
    }
}
