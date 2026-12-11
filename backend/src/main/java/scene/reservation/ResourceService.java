package scene.reservation;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import scene.club.ClubPermission;
import scene.club.RequiresClubMember;
import scene.club.RequiresClubPermission;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.notification.NotificationType;

/** 연습 공간 등록 · 수정 · 삭제 · 목록 (FN-3). 물품(ITEM)은 물품 예약 때 */
@Service
public class ResourceService {

    private final ReservationStore store;
    private final JdbcClient jdbc;
    private final Clock clock;

    ResourceService(ReservationStore store, JdbcClient jdbc, Clock clock) {
        this.store = store;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** 공간 하나의 값 전부. 입력 규칙은 컨트롤러 요청에서 이미 검사했다 */
    public record Input(String name, @Nullable String notice, @Nullable Integer capacity, ApprovalMode approvalMode,
            int bookingWindowDays, @Nullable Integer maxHours, boolean returnRecordEnabled) {
    }

    @RequiresClubMember
    @Transactional(readOnly = true)
    public ResourceList list(UUID clubId) {
        return new ResourceList(store.resources(clubId).stream().map(ResourceView::of).toList());
    }

    @RequiresClubPermission(ClubPermission.RESOURCE_MANAGE)
    @Transactional
    public ResourceView create(UUID clubId, long userId, Input input) {
        ReservationStore.ClubRow club = store.lockClub(clubId);
        checkName(club, input.name(), null);
        UUID created = jdbc.sql("""
                        INSERT INTO resources (club_id, kind, name, notice, capacity, approval_mode,
                                               booking_window_days, max_hours, return_record_enabled)
                        VALUES (:club, 'SPACE', :name, :notice, :capacity, :mode, :window, :maxHours, :returnRecord)
                        RETURNING public_id
                        """)
                .param("club", club.id())
                .param("name", input.name())
                .param("notice", input.notice())
                .param("capacity", input.capacity())
                .param("mode", input.approvalMode().name())
                .param("window", input.bookingWindowDays())
                .param("maxHours", input.maxHours())
                .param("returnRecord", input.returnRecordEnabled())
                .query(UUID.class)
                .single();
        return ResourceView.of(store.findResource(clubId, created));
    }

    /** 통째로 바꾼다. 승인 방식을 바꿔도 쌓인 대기는 그대로 둔다 (FN-3) */
    @RequiresClubPermission(ClubPermission.RESOURCE_MANAGE)
    @Transactional
    public ResourceView update(UUID clubId, long userId, UUID resourceId, Input input) {
        ReservationStore.ClubRow club = store.lockClub(clubId);
        ReservationStore.ResourceRow resource = store.lockResource(club, resourceId);
        checkName(club, input.name(), resource.id());
        jdbc.sql("""
                        UPDATE resources
                        SET name = :name, notice = :notice, capacity = :capacity, approval_mode = :mode,
                            booking_window_days = :window, max_hours = :maxHours, return_record_enabled = :returnRecord,
                            updated_at = :now
                        WHERE id = :id
                        """)
                .param("name", input.name())
                .param("notice", input.notice())
                .param("capacity", input.capacity())
                .param("mode", input.approvalMode().name())
                .param("window", input.bookingWindowDays())
                .param("maxHours", input.maxHours())
                .param("returnRecord", input.returnRecordEnabled())
                .param("now", ReservationStore.utc(clock.instant()))
                .param("id", resource.id())
                .update();
        return ResourceView.of(store.findResource(clubId, resourceId));
    }

    /** 지우면 시작 전 예약 · 차단을 모두 취소하고 예약 담당자에게 알린다 */
    @RequiresClubPermission(ClubPermission.RESOURCE_MANAGE)
    @Transactional
    public void delete(UUID clubId, long userId, UUID resourceId) {
        ReservationStore.ClubRow club = store.lockClub(clubId);
        ReservationStore.ResourceRow resource = store.lockResource(club, resourceId);
        Instant now = clock.instant();
        jdbc.sql("UPDATE resources SET deleted_at = :now, updated_at = :now WHERE id = :id")
                .param("now", ReservationStore.utc(now))
                .param("id", resource.id())
                .update();
        // 정기 예약(규칙 행)을 회차보다 먼저 쓴다
        jdbc.sql("UPDATE recurring_reservations SET canceled_at = :now, updated_at = :now "
                        + "WHERE resource_id = :id AND canceled_at IS NULL")
                .param("now", ReservationStore.utc(now))
                .param("id", resource.id())
                .update();
        store.notifyOwners(store.cancelFuture(resource.id(), EndReason.RESOURCE_DELETED, userId, now),
                NotificationType.RESERVATION_CANCELED, userId, now);
    }

    /** 동아리 안 살아 있는 공간끼리 이름 중복 금지. resources_club_name_key와 같은 식 */
    private void checkName(ReservationStore.ClubRow club, String name, @Nullable Long except) {
        boolean taken = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM resources
                                       WHERE club_id = :club AND deleted_at IS NULL AND id <> :except
                                         AND lower(name COLLATE "C") = lower(CAST(:name AS varchar) COLLATE "C"))
                        """)
                .param("club", club.id())
                .param("except", except == null ? 0L : except)
                .param("name", name)
                .query(Boolean.class)
                .single();
        if (taken) {
            throw new SceneException(ErrorCode.RESOURCE_NAME_TAKEN);
        }
    }
}
