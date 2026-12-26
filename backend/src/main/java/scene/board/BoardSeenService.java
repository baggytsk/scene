package scene.board;

import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.club.MembershipEnded;
import scene.club.RequiresClubMember;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;

/**
 * 게시판을 어디까지 봤는지 (부원마다 번호 하나, {@code club_memberships.board_seen_post_id}).
 * 새 글 수를 세는 데만 쓴다. 세는 곳은 {@link scene.club.MembershipQueryService#myClubs}
 */
@Service
public class BoardSeenService {

    private final BoardStore store;
    private final JdbcClient jdbc;

    BoardSeenService(BoardStore store, JdbcClient jdbc) {
        this.store = store;
        this.jdbc = jdbc;
    }

    /**
     * 전체 목록에서 본 가장 새 글을 적는다. 뒤로 가지 않는다. 시각이 아니라 앱이 실제로 받은 글을 적으므로,
     * 읽는 사이에 올라온 글은 새 글로 남는다. 그 사이 지운 글은 받고, 이 동아리의 글이 아니면 404
     */
    @RequiresClubMember
    @Transactional
    public void seen(UUID clubId, long userId, UUID postId) {
        long club = store.clubId(clubId);
        long post = jdbc.sql("SELECT id FROM posts WHERE club_id = :club AND public_id = :post")
                .param("club", club)
                .param("post", postId)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new SceneException(ErrorCode.POST_NOT_FOUND));
        jdbc.sql("""
                        UPDATE club_memberships SET board_seen_post_id = :post
                        WHERE club_id = :club AND user_id = :user AND status = 'ACTIVE'
                          AND (board_seen_post_id IS NULL OR board_seen_post_id < :post)
                        """)
                .param("post", post)
                .param("club", club)
                .param("user", userId)
                .update();
    }

    /** 나가기 · 강퇴 · 탈퇴가 끝날 때 비운다. 다시 가입하면 그때부터 센다 */
    @EventListener
    void memberLeft(MembershipEnded event) {
        jdbc.sql("UPDATE club_memberships SET board_seen_post_id = NULL WHERE club_id = :club AND user_id = :user")
                .param("club", event.clubId())
                .param("user", event.userId())
                .update();
    }
}
