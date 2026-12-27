package scene.board;

import java.util.List;
import java.util.UUID;

/** 동아리가 정한 글 카테고리. 일반(빈 값)과 공지는 여기에 없다 */
public record PostCategory(UUID categoryId, String name) {

    /**
     * 정한 순서
     *
     * @param reorderable 순서를 바꿀 수 있는 서버인지. 앞 서버의 응답에는 없어 앱이 버튼을 숨긴다
     */
    public record PostCategories(List<PostCategory> items, boolean reorderable) {
    }
}
