package scene.reservation;

import java.util.List;

/**
 * 물품 목록과 그 동아리에서 내가 신청했거나 빌린 것 (끝난 것은 빼고).
 * {@code availableCount}는 지금 빌려 간 사람이 없는 물품 수
 */
public record ItemList(List<ItemView> items, List<ItemReservationView> mine, int availableCount) {
}
