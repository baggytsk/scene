package scene.board;

import java.util.List;
import java.util.UUID;

/** 동아리가 정한 글 카테고리. 일반(빈 값)과 공지는 여기에 없다 */
public record PostCategory(UUID categoryId, String name) {

    /** 만든 순서 */
    public record PostCategories(List<PostCategory> items) {
    }
}
