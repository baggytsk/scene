package scene.board;

import java.sql.Timestamp;
import java.util.List;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import scene.user.WithdrawalCompleted;

/**
 * 탈퇴를 마칠 때 동아리 글 · 댓글. 고르지 않았으면 작성자 없이 남고(이름은 회원 상태로 가린다), 골랐으면 지운다.
 * 지운 글의 내용은 예전에 지운 것까지 비운다. 행은 다른 사람의 댓글이 가리켜서 남긴다.
 */
@Component
class BoardWithdrawal {

    /** 제목 · 본문은 비울 수 없는 칸이라 (1자 이상) */
    private static final String ERASED = "(지워진 글)";

    private final JdbcClient jdbc;
    private final BoardStore store;

    BoardWithdrawal(JdbcClient jdbc, BoardStore store) {
        this.jdbc = jdbc;
        this.store = store;
    }

    @EventListener
    void completed(WithdrawalCompleted event) {
        long user = event.userId();
        jdbc.sql("DELETE FROM post_likes WHERE user_id = :user").param("user", user).update();
        jdbc.sql("DELETE FROM post_comment_likes WHERE user_id = :user").param("user", user).update();
        if (event.deletePosts()) {
            Timestamp now = Timestamp.from(event.at());
            List<Long> posts = jdbc.sql("""
                            UPDATE posts SET deleted_at = :now, deleted_by_user_id = :user, pinned_at = NULL, updated_at = :now
                            WHERE author_user_id = :user AND deleted_at IS NULL
                            RETURNING id
                            """)
                    .param("now", now)
                    .param("user", user)
                    .query(Long.class)
                    .list();
            posts.forEach(store::discardPhotos);
            jdbc.sql("""
                            UPDATE post_comments SET deleted_at = :now, deleted_by_user_id = :user
                            WHERE author_user_id = :user AND deleted_at IS NULL
                            """)
                    .param("now", now)
                    .param("user", user)
                    .update();
        }
        jdbc.sql("""
                        UPDATE posts SET title = :erased, body = :erased, schedule_place = NULL
                        WHERE author_user_id = :user AND deleted_at IS NOT NULL
                        """)
                .param("erased", ERASED)
                .param("user", user)
                .update();
        jdbc.sql("UPDATE post_comments SET body = :erased WHERE author_user_id = :user AND deleted_at IS NOT NULL")
                .param("erased", ERASED)
                .param("user", user)
                .update();
    }
}
