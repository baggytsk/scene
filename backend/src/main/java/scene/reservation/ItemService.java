package scene.reservation;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.club.ClubPermission;
import scene.club.RequiresClubPermission;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.notification.NotificationType;

/** 물품 등록 · 수정 · 삭제 (FN-4). 물품 한 행 = 한 개. 목록 · 상세는 {@link ItemReservationService} */
@Service
public class ItemService {

    private final ReservationStore store;
    private final JdbcClient jdbc;
    private final Clock clock;

    ItemService(ReservationStore store, JdbcClient jdbc, Clock clock) {
        this.store = store;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record Input(String name, @Nullable String notice, ApprovalMode approvalMode,
            @Nullable Places places) {
    }

    /** 보관 장소 · 대여 장소. 통째로 비면(이 칸을 모르는 이전 앱) 고칠 때 지금 값을 지킨다 */
    public record Places(@Nullable String storage, @Nullable String pickup) {
    }

    /** @return 만든 물품의 공개 ID */
    @RequiresClubPermission(ClubPermission.ITEM_MANAGE)
    @Transactional
    public UUID create(UUID clubId, long userId, Input input) {
        ReservationStore.ClubRow club = store.lockClub(clubId, userId, ClubPermission.ITEM_MANAGE);
        store.checkResourceName(club, input.name(), null);
        return jdbc.sql("""
                        INSERT INTO resources (club_id, kind, name, notice, approval_mode, storage_place,
                                               pickup_place, sort_order)
                        VALUES (:club, :kind, :name, :notice, :mode, :storage, :pickup, %s)
                        RETURNING public_id
                        """.formatted(ReservationStore.LAST))
                .param("kind", ResourceKind.ITEM.name())
                .param("club", club.id())
                .param("name", input.name())
                .param("notice", input.notice())
                .param("mode", input.approvalMode().name())
                .param("storage", input.places() == null ? null : input.places().storage())
                .param("pickup", input.places() == null ? null : input.places().pickup())
                .query(UUID.class)
                .single();
    }

    /** 순서를 통째로 정한다 */
    @RequiresClubPermission(ClubPermission.ITEM_MANAGE)
    @Transactional
    public void reorder(UUID clubId, long userId, List<UUID> itemIds) {
        store.reorder(store.lockClub(clubId, userId, ClubPermission.ITEM_MANAGE), ResourceKind.ITEM, itemIds);
    }

    /** 통째로 바꾼다. 승인 방식을 바꿔도 쌓인 대기는 그대로 둔다 */
    @RequiresClubPermission(ClubPermission.ITEM_MANAGE)
    @Transactional
    public void update(UUID clubId, long userId, UUID itemId, Input input) {
        ReservationStore.ClubRow club = store.lockClub(clubId, userId, ClubPermission.ITEM_MANAGE);
        ReservationStore.ResourceRow item = store.lockItem(club, itemId);
        store.checkResourceName(club, input.name(), item.id());
        Places places = input.places() == null ? new Places(item.storagePlace(), item.pickupPlace()) : input.places();
        jdbc.sql("""
                        UPDATE resources SET name = :name, notice = :notice, approval_mode = :mode,
                                             storage_place = :storage, pickup_place = :pickup, updated_at = :now
                        WHERE id = :id
                        """)
                .param("name", input.name())
                .param("notice", input.notice())
                .param("mode", input.approvalMode().name())
                .param("storage", places.storage())
                .param("pickup", places.pickup())
                .param("now", ReservationStore.utc(clock.instant()))
                .param("id", item.id())
                .update();
    }

    /** 시작 전 예약은 취소하고 알린다. 빌려 간 채면 지우지 않는다. 지난 대여 기록은 남는다 */
    @RequiresClubPermission(ClubPermission.ITEM_MANAGE)
    @Transactional
    public void delete(UUID clubId, long userId, UUID itemId) {
        ReservationStore.ClubRow club = store.lockClub(clubId, userId, ClubPermission.ITEM_MANAGE);
        ReservationStore.ResourceRow item = store.lockItem(club, itemId);
        Instant now = clock.instant();
        boolean out = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM reservations
                                       WHERE resource_id = :id AND status = 'CONFIRMED' AND starts_at <= :now)
                        """)
                .param("id", item.id())
                .param("now", ReservationStore.utc(now))
                .query(Boolean.class)
                .single();
        if (out) {
            throw new SceneException(ErrorCode.ITEM_NOT_RETURNED);
        }
        jdbc.sql("UPDATE resources SET deleted_at = :now, updated_at = :now WHERE id = :id")
                .param("now", ReservationStore.utc(now))
                .param("id", item.id())
                .update();
        store.notifyOwners(store.cancelFuture(item, EndReason.RESOURCE_DELETED, userId, now),
                NotificationType.RESERVATION_CANCELED, userId, now);
    }
}
