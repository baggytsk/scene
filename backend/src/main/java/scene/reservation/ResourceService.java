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
import scene.club.RequiresClubMember;
import scene.club.RequiresClubPermission;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.time.SceneTime;
import scene.notification.NotificationType;

/** 연습 공간 등록 · 수정 · 삭제 · 목록 (FN-3). 물품은 {@link ItemService} */
@Service
public class ResourceService {

    private final ReservationStore store;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final MaintenanceService maintenance;

    ResourceService(ReservationStore store, JdbcClient jdbc, Clock clock, MaintenanceService maintenance) {
        this.maintenance = maintenance;
        this.store = store;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * 공간 하나의 값 전부. 입력 규칙은 컨트롤러 요청에서 이미 검사했다.
     * {@code noticeConsentRequired}가 비면 이 값을 모르는 이전 앱: 새 공간은 끔, 고칠 때는 지금 값.
     * {@code openHours}도 같다: 새 공간은 제한 없음, 고칠 때는 지금 값. {@code opening}도 같다: 새 공간은 매일
     */
    public record Input(String name, @Nullable String notice, @Nullable Integer capacity, ApprovalMode approvalMode,
            int bookingWindowDays, @Nullable Integer maxHours, boolean returnRecordEnabled,
            @Nullable Boolean noticeConsentRequired, @Nullable OpenHours openHours,
            @Nullable Opening opening) {

        /** 주의사항이 비면 동의를 받을 글이 없다 */
        boolean consent(boolean current) {
            return notice != null && (noticeConsentRequired == null ? current : noticeConsentRequired);
        }
    }

    /** 예약이 열리는 방식. 요일(1 월 ~ 7 일)이 비면 매일 하루씩 */
    public record Opening(@Nullable Integer weekday) {

        /** 매주 한 번 여는데 기간이 7일보다 짧으면 다음에 열릴 때까지 빈 날이 생긴다 */
        void check(int bookingWindowDays) {
            if (weekday != null && bookingWindowDays < 7) {
                throw new SceneException(ErrorCode.VALIDATION_FAILED);
            }
        }
    }

    /** 예약 가능 시간 (서울). 끝이 시작보다 이르면 다음 날까지 */
    public record OpenHours(int openHour, int closeHour) {

        static final OpenHours ALWAYS = new OpenHours(0, 24);

        public OpenHours {
            if (openHour == closeHour) {
                throw new SceneException(ErrorCode.VALIDATION_FAILED);
            }
        }
    }

    @RequiresClubMember
    @Transactional(readOnly = true)
    public ResourceList list(UUID clubId) {
        return new ResourceList(store.resources(clubId).stream()
                .map(r -> ResourceView.of(r, SceneTime.date(clock.instant()), maintenance.current(r.id())))
                .toList(), true);
    }

    /** 순서를 통째로 정한다 */
    @RequiresClubPermission(ClubPermission.RESOURCE_MANAGE)
    @Transactional
    public void reorder(UUID clubId, long userId, List<UUID> resourceIds) {
        store.reorder(store.lockClub(clubId, userId, ClubPermission.RESOURCE_MANAGE), ResourceKind.SPACE, resourceIds);
    }

    private ResourceView view(UUID clubId, UUID resourceId) {
        ReservationStore.ResourceRow resource = store.findResource(clubId, resourceId);
        return ResourceView.of(resource, SceneTime.date(clock.instant()), maintenance.current(resource.id()));
    }

    @RequiresClubPermission(ClubPermission.RESOURCE_MANAGE)
    @Transactional
    public ResourceView create(UUID clubId, long userId, Input input) {
        ReservationStore.ClubRow club = store.lockClub(clubId, userId, ClubPermission.RESOURCE_MANAGE);
        store.checkResourceName(club, input.name(), null);
        OpenHours hours = input.openHours() == null ? OpenHours.ALWAYS : input.openHours();
        Opening opening = input.opening() == null ? new Opening(null) : input.opening();
        opening.check(input.bookingWindowDays());
        UUID created = jdbc.sql("""
                        INSERT INTO resources (club_id, kind, name, notice, capacity, approval_mode,
                                               booking_window_days, max_hours, return_record_enabled,
                                               notice_consent_required, open_hour, close_hour,
                                               booking_open_weekday, sort_order)
                        VALUES (:club, 'SPACE', :name, :notice, :capacity, :mode, :window, :maxHours, :returnRecord,
                                :consent, :openHour, :closeHour, :openWeekday, %s)
                        RETURNING public_id
                        """.formatted(ReservationStore.LAST))
                .param("kind", ResourceKind.SPACE.name())
                .param("club", club.id())
                .param("name", input.name())
                .param("notice", input.notice())
                .param("capacity", input.capacity())
                .param("mode", input.approvalMode().name())
                .param("window", input.bookingWindowDays())
                .param("maxHours", input.maxHours())
                .param("returnRecord", input.returnRecordEnabled())
                .param("consent", input.consent(false))
                .param("openHour", hours.openHour())
                .param("closeHour", hours.closeHour())
                .param("openWeekday", opening.weekday())
                .query(UUID.class)
                .single();
        return view(clubId, created);
    }

    /** 통째로 바꾼다. 승인 방식을 바꿔도 쌓인 대기는 그대로 둔다 (FN-3) */
    @RequiresClubPermission(ClubPermission.RESOURCE_MANAGE)
    @Transactional
    public ResourceView update(UUID clubId, long userId, UUID resourceId, Input input) {
        ReservationStore.ClubRow club = store.lockClub(clubId, userId, ClubPermission.RESOURCE_MANAGE);
        ReservationStore.ResourceRow resource = store.lockResource(club, resourceId);
        store.checkResourceName(club, input.name(), resource.id());
        OpenHours hours = input.openHours() == null ? new OpenHours(resource.openHour(), resource.closeHour())
                : input.openHours();
        Opening opening = input.opening() == null ? new Opening(resource.bookingOpenWeekday()) : input.opening();
        opening.check(input.bookingWindowDays());
        jdbc.sql("""
                        UPDATE resources
                        SET name = :name, notice = :notice, capacity = :capacity, approval_mode = :mode,
                            booking_window_days = :window, max_hours = :maxHours, return_record_enabled = :returnRecord,
                            notice_consent_required = :consent, open_hour = :openHour, close_hour = :closeHour,
                            booking_open_weekday = :openWeekday,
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
                .param("consent", input.consent(resource.noticeConsentRequired()))
                .param("openHour", hours.openHour())
                .param("closeHour", hours.closeHour())
                .param("openWeekday", opening.weekday())
                .param("now", ReservationStore.utc(clock.instant()))
                .param("id", resource.id())
                .update();
        return view(clubId, resourceId);
    }

    /** 지우면 시작 전 예약 · 차단을 모두 취소하고 예약 담당자에게 알린다 */
    @RequiresClubPermission(ClubPermission.RESOURCE_MANAGE)
    @Transactional
    public void delete(UUID clubId, long userId, UUID resourceId) {
        ReservationStore.ClubRow club = store.lockClub(clubId, userId, ClubPermission.RESOURCE_MANAGE);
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
        store.notifyOwners(store.cancelFuture(resource, EndReason.RESOURCE_DELETED, userId, now),
                NotificationType.RESERVATION_CANCELED, userId, now);
    }
}
