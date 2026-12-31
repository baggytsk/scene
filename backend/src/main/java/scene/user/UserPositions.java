package scene.user;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import scene.common.code.Genre;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.time.SceneTime;

/** 내 포지션. 행사의 참가 자격 확인과 내 장르에 쓴다. 주 장르 말고는 본인에게만 나간다 */
@Component
public class UserPositions {

    /** 주 장르 하나와 부 장르 둘까지 */
    static final int MAX_GENRES = 3;
    private static final Position EMPTY = new Position(null, null, List.of());

    private final JdbcClient jdbc;
    private final Clock clock;

    UserPositions(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * @param danceMajor 춤이나 무용을 전공했거나 전공하고 있나. 안 적었으면 없음
     * @param joinedYear 춤 동아리나 크루에 처음 들어간 해
     * @param genres     내 장르, 고른 순서로 셋까지. 첫 번째가 주 장르이고 부원에게는 그것만 나간다
     */
    public record Position(@Nullable Boolean danceMajor, @Nullable Integer joinedYear, List<Genre> genres) {
    }

    Position of(long userId) {
        return jdbc.sql("""
                        SELECT dance_major, joined_year, array_to_string(genres, ',') AS genres
                        FROM user_positions WHERE user_id = :user
                        """)
                .param("user", userId)
                .query((rs, n) -> new Position(rs.getObject("dance_major", Boolean.class),
                        rs.getObject("joined_year", Integer.class), genres(rs.getString("genres"))))
                .optional()
                .orElse(EMPTY);
    }

    /** 통째로 바꾼다 */
    @Transactional
    void save(long userId, Position position) {
        Instant now = clock.instant();
        if (position.joinedYear() != null && position.joinedYear() > SceneTime.date(now).getYear()
                || position.genres().contains(Genre.ALL)
                || new HashSet<>(position.genres()).size() != position.genres().size()) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        jdbc.sql("""
                        INSERT INTO user_positions (user_id, dance_major, joined_year, genres, updated_at)
                        VALUES (:user, :major, :year, string_to_array(:genres, ','), :now)
                        ON CONFLICT (user_id) DO UPDATE
                        SET dance_major = excluded.dance_major, joined_year = excluded.joined_year,
                            genres = excluded.genres, updated_at = excluded.updated_at
                        """)
                .param("user", userId)
                .param("major", position.danceMajor(), java.sql.Types.BOOLEAN)
                .param("year", position.joinedYear(), java.sql.Types.SMALLINT)
                .param("genres", position.genres().stream().map(Genre::name).collect(Collectors.joining(",")))
                .param("now", Timestamp.from(now))
                .update();
    }

    @EventListener
    void withdrawn(WithdrawalCompleted event) {
        jdbc.sql("DELETE FROM user_positions WHERE user_id = :user").param("user", event.userId()).update();
    }

    /** 쉼표로 이은 장르. 순서를 지킨다 */
    public static List<Genre> genres(@Nullable String joined) {
        return joined == null || joined.isEmpty() ? List.of()
                : Arrays.stream(joined.split(",")).map(Genre::valueOf).toList();
    }
}
