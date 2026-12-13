package scene.board;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * 글 · 댓글 작성자. 지금 활동 부원이 아니면(나감 · 강퇴 · 탈퇴) {@code left}만 참이고 나머지는 비어 있다
 * → 앱은 "(탈퇴한 부원)". 실명은 싣지 않는다 (부원 목록에서 권한자만).
 *
 * @param nickname 동아리 닉네임, 없으면 전역 닉네임
 * @param roleName 역할 이름 (소유자도 역할 이름)
 */
public record PostAuthor(boolean left, @Nullable UUID userId, @Nullable String nickname, @Nullable String roleName) {

    static final PostAuthor LEFT = new PostAuthor(true, null, null, null);
}
