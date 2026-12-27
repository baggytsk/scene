package scene.board;

import java.util.HashSet;
import java.util.List;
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
 * <p>만들기 · 순서 · 지우기는 동아리 행을 배타로 잡는다. 글쓰기는 같은 행을 {@code FOR SHARE}로 잡으므로,
 * 개수가 넘지 않고 지우기(글의 카테고리를 비움)와 글 고치기가 서로를 기다리지 않는다.
 */
@Service
public class PostCategoryService {

    static final int LIMIT = 5;

    /** 화면이 이미 쓰는 이름 */
    private static final Set<String> RESERVED = Set.of("전체", "공지", "일반");

    /** 정한 순서. 0은 순서를 모르는 앞 서버가 만든 것이라 맨 뒤에 */
    private static final String IN_ORDER = "ORDER BY sort_order = 0, sort_order, id";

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
                jdbc.sql("SELECT public_id, name FROM post_categories WHERE club_id = :club " + IN_ORDER)
                        .param("club", store.clubId(clubId))
                        .query((rs, n) -> new PostCategory(rs.getObject("public_id", UUID.class), rs.getString("name")))
                        .list(), true);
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
        // 순서를 모르는 앞 서버가 만든 행(sort_order=0)은 지금 순서대로 뒤에 번호를 준다.
        // 그러지 않으면 새 카테고리가 그 행들보다 앞에 놓인다
        jdbc.sql("""
                        UPDATE post_categories
                        SET sort_order = numbered.at
                        FROM (SELECT id,
                                     (SELECT coalesce(max(sort_order), 0) FROM post_categories WHERE club_id = :club)
                                             + row_number() OVER (ORDER BY id) AS at
                              FROM post_categories
                              WHERE club_id = :club AND sort_order = 0) numbered
                        WHERE post_categories.id = numbered.id
                        """)
                .param("club", club)
                .update();
        return new PostCategory(jdbc.sql("""
                        INSERT INTO post_categories (club_id, name, sort_order)
                        VALUES (:club, :name,
                                (SELECT coalesce(max(sort_order), 0) + 1 FROM post_categories WHERE club_id = :club))
                        RETURNING public_id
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

    /**
     * 순서를 통째로 정한다. 지금 있는 카테고리를 한 번씩 모두 보내야 한다:
     * 보는 사이 다른 사람이 만들거나 지웠으면 바꾸지 않고 다시 보게 한다.
     */
    @RequiresClubPermission(ClubPermission.CLUB_MANAGE)
    @Transactional
    public PostCategory.PostCategories reorder(UUID clubId, long userId, List<UUID> categoryIds) {
        long club = manage(clubId, userId, true);
        List<UUID> now = jdbc.sql("SELECT public_id FROM post_categories WHERE club_id = :club")
                .param("club", club)
                .query(UUID.class)
                .list();
        if (now.size() != categoryIds.size() || !Set.copyOf(now).equals(new HashSet<>(categoryIds))) {
            throw new SceneException(ErrorCode.POST_CATEGORIES_CHANGED);
        }
        for (int i = 0; i < categoryIds.size(); i++) {
            jdbc.sql("UPDATE post_categories SET sort_order = :at WHERE club_id = :club AND public_id = :category")
                    .param("at", i + 1)
                    .param("club", club)
                    .param("category", categoryIds.get(i))
                    .update();
        }
        return list(clubId);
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
