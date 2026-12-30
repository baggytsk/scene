package scene.activity;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.board.BoardQueryService;
import scene.reservation.ReservationBrowseService;

/** 내 활동: 지금 활동 중인 동아리마다 숫자. 세는 조건은 눌렀을 때 나오는 목록의 것을 그대로 쓴다. 본인만 본다 */
@Service
public class ClubActivityService {

    private final JdbcClient jdbc;
    private final ReservationBrowseService reservations;
    private final BoardQueryService board;

    ClubActivityService(JdbcClient jdbc, ReservationBrowseService reservations, BoardQueryService board) {
        this.jdbc = jdbc;
        this.reservations = reservations;
        this.board = board;
    }

    public record ClubActivities(List<ClubActivity> items) {
    }

    /**
     * @param upcomingReservations 앞으로의 연습 공간 예약 (확정 + 승인 대기, 함께 쓰는 것도). 물품은 세지 않는다
     * @param posts                내 글, {@code comments} 내 댓글, {@code likedPosts} 좋아요한 글. 지운 것은 뺀다
     */
    public record ClubActivity(UUID clubId, String name, int upcomingReservations, int posts, int comments,
            int likedPosts) {
    }

    @Transactional(readOnly = true)
    public ClubActivities mine(long userId) {
        Map<Long, Integer> upcoming = reservations.upcomingCounts(userId);
        Map<Long, Integer> posts = board.postCounts(userId);
        Map<Long, Integer> comments = board.commentCounts(userId);
        Map<Long, Integer> liked = board.likedCounts(userId);
        return new ClubActivities(jdbc.sql("""
                        SELECT c.id, c.public_id, c.name FROM club_memberships m
                        JOIN clubs c ON c.id = m.club_id AND c.deleted_at IS NULL
                        WHERE m.user_id = :user AND m.status = 'ACTIVE'
                        ORDER BY m.joined_at DESC NULLS LAST, c.id
                        """)
                .param("user", userId)
                .query((rs, n) -> {
                    long club = rs.getLong("id");
                    return new ClubActivity(rs.getObject("public_id", UUID.class), rs.getString("name"),
                            upcoming.getOrDefault(club, 0), posts.getOrDefault(club, 0),
                            comments.getOrDefault(club, 0), liked.getOrDefault(club, 0));
                })
                .list());
    }
}
