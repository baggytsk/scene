package scene.reservation;

import java.util.List;

/**
 * 공간 목록 (정한 순서).
 *
 * @param reorderable 순서를 바꿀 수 있는 서버인지. 앞 서버의 응답에는 없어 앱이 버튼을 숨긴다. 1년까지 열어 두기도 함께 안다
 */
public record ResourceList(List<ResourceView> items, boolean reorderable) {
}
