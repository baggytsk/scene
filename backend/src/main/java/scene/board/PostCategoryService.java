package scene.board;

import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.club.ClubPermission;
import scene.club.RequiresClubMember;
import scene.club.RequiresClubPermission;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;

/**
 * 동아리가 정하는 글 카테고리 (FN-5). 같은 이름은 {@code post_categories_club_name_key}가 막는다.
 *
 * <p>만들기 · 지우기는 동아리 행을 배타로 잡는다. 글쓰기는 같은 행을 {@code FOR SHARE}로 잡으므로,
 * 개수가 넘지 않고 지우기(글의 카테고리를 비움)와 글 고치기가 서로를 기다리지 않는다.
 */
@Service
public class PostCategoryService {

    static final int LIMIT = 5;

    /** 화면이 이미 쓰는 이름 */
    private static final Set<String> RESERVED = Set.of("전체", "공지", "일반");

    private final BoardStore store;
    private final JdbcClient jdbc;

    PostCategoryService(BoardStore store, JdbcClient jdbc) {
        this.store = store;
        this.jdbc = jdbc;
    }

    @RequiresClubMember
    @Transactional(readOnly = true)
    public PostCategory.PostCategories list(UUID clubId) {
        return new PostCategory.PostCategories(
                jdbc.sql("SELECT public_id, name FROM post_categories WHERE club_id = :club ORDER BY id")
                        .param("club", store.clubId(clubId))
                        .query((rs, n) -> new PostCategory(rs.getObject("public_id", UUID.class), rs.getString("name")))
                        .list());
    }

    @RequiresClubPermission(ClubPermission.CLUB_MANAGE)
    @Transactional
    public PostCategory create(UUID clubId, long userId, String name) {
        long club = manage(clubId, userId, true);
        checkName(name);
        int count = jdbc.sql("SELECT count(*) FROM post_categories WHERE club_id = :club")
                .param("club", club)
                .query(Integer.class)
                .single();
        if (count >= LIMIT) {
            throw new SceneException(ErrorCode.POST_CATEGORY_LIMIT);
        }
        return new PostCategory(jdbc.sql("""
                        INSERT INTO post_categories (club_id, name) VALUES (:club, :name) RETURNING public_id
                        """)
                .param("club", club)
                .param("name", name)
                .query(UUID.class)
                .single(), name);
    }

    @RequiresClubPermission(ClubPermission.CLUB_MANAGE)
    @Transactional
    public PostCategory rename(UUID clubId, long userId, UUID categoryId, String name) {
        long club = manage(clubId, userId, false);
        checkName(name);
        int changed = jdbc.sql("UPDATE post_categories SET name = :name WHERE club_id = :club AND public_id = :category")
                .param("name", name)
                .param("club", club)
                .param("category", categoryId)
                .update();
        if (changed == 0) {
            throw new SceneException(ErrorCode.POST_CATEGORY_NOT_FOUND);
        }
        return new PostCategory(categoryId, name);
    }

    /** 그 카테고리의 글은 일반이 된다 (외래 키의 {@code ON DELETE SET NULL}) */
    @RequiresClubPermission(ClubPermission.CLUB_MANAGE)
    @Transactional
    public void delete(UUID clubId, long userId, UUID categoryId) {
        long club = manage(clubId, userId, true);
        int deleted = jdbc.sql("DELETE FROM post_categories WHERE club_id = :club AND public_id = :category")
                .param("club", club)
                .param("category", categoryId)
                .update();
        if (deleted == 0) {
            throw new SceneException(ErrorCode.POST_CATEGORY_NOT_FOUND);
        }
    }

    private long manage(UUID clubId, long userId, boolean exclusive) {
        long club = store.lockClub(clubId, exclusive);
        store.writer(club, userId).require(ClubPermission.CLUB_MANAGE);
        return club;
    }

    private static void checkName(String name) {
        if (RESERVED.contains(name)) {
            throw new SceneException(ErrorCode.POST_CATEGORY_NAME_TAKEN);
        }
    }
}
