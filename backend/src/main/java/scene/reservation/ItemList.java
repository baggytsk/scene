package scene.reservation;

import java.util.List;

/**
 * 물품 목록과 그 동아리에서 내가 신청했거나 빌린 것 (끝난 것은 빼고).
 * {@code availableCount}는 지금 빌려 간 사람이 없는 물품 수.
 * {@code reorderable}은 순서를 바꿀 수 있는 서버인지. 앞 서버의 응답에는 없어 앱이 버튼을 숨긴다
 */
public record ItemList(List<ItemView> items, List<ItemReservationView> mine, int availableCount, boolean reorderable) {
}
