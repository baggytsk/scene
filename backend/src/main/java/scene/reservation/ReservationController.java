package scene.reservation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.hibernate.validator.constraints.UniqueElements;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import scene.common.error.ErrorCode;
import scene.common.error.SceneException;
import scene.common.moderation.CleanText;
import scene.common.security.SceneAuthentication;
import scene.user.ProfileText;

/** 연습 공간 · 예약 · 차단 시간 (FN-3). 시각은 ISO-8601 오프셋 포함, 시간표 날짜는 서울 기준 */
@RestController
class ReservationController {

    private final ResourceService resources;
    private final ReservationService reservations;
    private final ReservationReturnService returns;
    private final ReservationBrowseService browse;
    private final MaintenanceService maintenance;

    ReservationController(ResourceService resources, ReservationService reservations,
            ReservationReturnService returns, ReservationBrowseService browse, MaintenanceService maintenance) {
        this.browse = browse;
        this.maintenance = maintenance;
        this.resources = resources;
        this.reservations = reservations;
        this.returns = returns;
    }

    // ── 공간 ──

    @GetMapping("/clubs/{clubId}/resources")
    ResourceList listResources(@PathVariable UUID clubId) {
        return resources.list(clubId);
    }

    @PostMapping("/clubs/{clubId}/resources")
    ResponseEntity<ResourceView> createResource(SceneAuthentication user, @PathVariable UUID clubId,
            @Valid @RequestBody ResourceRequest body) {
        ResourceView created = resources.create(clubId, user.userId(), body.input());
        return ResponseEntity.created(URI.create("/clubs/" + clubId + "/resources/" + created.resourceId()))
                .body(created);
    }

    /** 통째로 바꾼다 */
    @PutMapping("/clubs/{clubId}/resources/{resourceId}")
    ResourceView updateResource(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID resourceId,
            @Valid @RequestBody ResourceRequest body) {
        return resources.update(clubId, user.userId(), resourceId, body.input());
    }

    /** 순서를 통째로 정한다. 지금 있는 공간과 다르면 409 */
    @PutMapping("/clubs/{clubId}/resources/order")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reorderResources(SceneAuthentication user, @PathVariable UUID clubId,
            @Valid @RequestBody ResourceOrderRequest body) {
        resources.reorder(clubId, user.userId(), body.resourceIds());
    }

    record ResourceOrderRequest(@NotNull @Size(max = 500) List<@NotNull UUID> resourceIds) {
    }

    /** 시작 전 예약 · 차단도 모두 취소된다 */
    @DeleteMapping("/clubs/{clubId}/resources/{resourceId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteResource(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID resourceId) {
        resources.delete(clubId, user.userId(), resourceId);
    }

    /** {@code from} ~ {@code to}(서울 날짜, 둘 다 포함, 최대 31일) */
    @GetMapping("/clubs/{clubId}/resources/{resourceId}/timetable")
    Timetable timetable(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID resourceId,
            @RequestParam LocalDate from, @RequestParam LocalDate to) {
        return reservations.timetable(clubId, user.userId(), resourceId, from, to);
    }

    // ── 예약 ──

    /** 예약 승인 권한자가 넣으면 바로 확정, 아니면 공간의 승인 방식대로 */
    @PostMapping("/clubs/{clubId}/reservations")
    ResponseEntity<ReservationView> reserve(SceneAuthentication user, @PathVariable UUID clubId,
            @Valid @RequestBody ReservationRequest body) {
        ReservationView created = reservations.create(clubId, user.userId(),
                new ReservationService.NewReservation(body.resourceId(), body.startsAt(), body.endsAt(),
                        body.memo(), body.ownerId(),
                        body.participantIds() == null ? Set.of() : body.participantIds(),
                        body.agreedNoticeHash(), Boolean.TRUE.equals(body.openToShare())));
        return ResponseEntity.created(URI.create("/clubs/" + clubId + "/reservations/" + created.reservationId()))
                .body(created);
    }

    @PostMapping("/clubs/{clubId}/reservations/{reservationId}/approve")
    ReservationView approveReservation(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID reservationId) {
        return reservations.approve(clubId, user.userId(), reservationId);
    }

    /** 공간 · 물품. 본문 없이도 된다 */
    @PostMapping("/clubs/{clubId}/reservations/{reservationId}/reject")
    ReservationView rejectReservation(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID reservationId,
            @Valid @RequestBody(required = false) @Nullable ReservationRejectRequest body) {
        return reservations.reject(clubId, user.userId(), reservationId, body == null ? null : body.reason(),
                body != null && Boolean.TRUE.equals(body.shareReason()));
    }

    /** 예약 승인 권한자가 잘못 적은 거절 사유를 지운다 */
    @DeleteMapping("/clubs/{clubId}/reservations/{reservationId}/reject-reason")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteRejectReason(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID reservationId) {
        reservations.deleteRejectReason(clubId, user.userId(), reservationId);
    }

    @PostMapping("/clubs/{clubId}/reservations/{reservationId}/cancel")
    ReservationView cancelReservation(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID reservationId) {
        return reservations.cancel(clubId, user.userId(), reservationId);
    }

    /** 함께하는 사람에서 빠지기 */
    @DeleteMapping("/clubs/{clubId}/reservations/{reservationId}/participants/me")
    ResponseEntity<Void> leaveReservation(SceneAuthentication user, @PathVariable UUID clubId,
            @PathVariable UUID reservationId) {
        reservations.leaveReservation(clubId, user.userId(), reservationId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/clubs/{clubId}/reservations/{reservationId}/owner")
    ReservationView changeReservationOwner(SceneAuthentication user, @PathVariable UUID clubId,
            @PathVariable UUID reservationId, @Valid @RequestBody OwnerRequest body) {
        return reservations.changeOwner(clubId, user.userId(), reservationId, body.userId());
    }

    /** 예약 한 건 (부원) */
    @GetMapping("/clubs/{clubId}/reservations/{reservationId}")
    ReservationDetail reservation(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID reservationId) {
        return reservations.detail(clubId, user.userId(), reservationId);
    }

    /** 승인 대기 목록. {@code status}는 {@code PENDING}만 받는다 */
    @GetMapping("/clubs/{clubId}/reservations")
    ReservationList listReservations(SceneAuthentication user, @PathVariable UUID clubId,
            @RequestParam ReservationStatus status) {
        if (status != ReservationStatus.PENDING) {
            throw new SceneException(ErrorCode.VALIDATION_FAILED);
        }
        return reservations.pendingReservations(clubId, user.userId());
    }

    /** 이 동아리의 내 예약: 다가오는 · 지난 · 거절, 취소. 뒤의 둘은 90일, 최대 100개 */
    @GetMapping("/clubs/{clubId}/reservations/mine")
    ReservationBrowse.ReservationRecords myClubReservations(SceneAuthentication user, @PathVariable UUID clubId,
            @RequestParam ReservationBrowse.MineType type) {
        return browse.mine(clubId, user.userId(), type);
    }

    /** 예약 승인 권한자: 최근 7일에 승인 · 거절한 것 20개 */
    @GetMapping("/clubs/{clubId}/reservations/recent-decisions")
    ReservationBrowse.ReservationRecords recentDecisions(SceneAuthentication user, @PathVariable UUID clubId) {
        return browse.recentDecisions(clubId, user.userId());
    }

    /** 동아리의 오늘(서울) 확정 예약 전부 (부원) */
    @GetMapping("/clubs/{clubId}/reservations/today")
    ReservationBrowse.TodayReservations todayReservations(@PathVariable UUID clubId) {
        return browse.today(clubId);
    }

    /** {@code startsAt}부터 {@code hours}시간이 찼을 때 권하는 다른 시간 · 공간 */
    @GetMapping("/clubs/{clubId}/free-slots")
    ReservationBrowse.FreeSlots freeSlots(SceneAuthentication user, @PathVariable UUID clubId,
            @RequestParam UUID resourceId, @RequestParam Instant startsAt,
            @RequestParam @Min(1) @Max(24) int hours) {
        return browse.freeSlots(clubId, user.userId(), resourceId, startsAt, hours);
    }

    /** 최근 90일에 나와 함께 쓴 부원 */
    @GetMapping("/clubs/{clubId}/members/recent-partners")
    ReservationBrowse.RecentPartners recentPartners(SceneAuthentication user, @PathVariable UUID clubId) {
        return browse.recentPartners(clubId, user.userId());
    }

    /** 내 다가오는 일정 */
    @GetMapping("/me/reservations")
    UpcomingReservations myReservations(SceneAuthentication user) {
        return reservations.upcoming(user.userId());
    }

    // ── 사용 후 기록 ──

    /** 남기기 · 고치기 (통째로). 담당자가 끝난 뒤 24시간 안에, 확인되기 전까지 */
    @PutMapping("/clubs/{clubId}/reservations/{reservationId}/return")
    ReturnRecord writeReturn(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID reservationId,
            @Valid @RequestBody ReturnRequest body) {
        return returns.write(clubId, user.userId(), reservationId, body.message(), body.photoIds());
    }

    @PostMapping("/clubs/{clubId}/reservations/{reservationId}/return/confirm")
    ReturnRecord confirmReturn(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID reservationId) {
        return returns.confirm(clubId, user.userId(), reservationId);
    }

    /** 예약 승인 권한자: 최근 7일에 끝난 예약의 기록 상태 + 확인 전 기록 */
    @GetMapping("/clubs/{clubId}/reservation-returns")
    ReturnList listReturns(SceneAuthentication user, @PathVariable UUID clubId) {
        return returns.list(clubId, user.userId());
    }

    // ── 차단 시간 ──

    @PostMapping("/clubs/{clubId}/resources/{resourceId}/blocks")
    ResponseEntity<ReservationView> blockTime(SceneAuthentication user, @PathVariable UUID clubId,
            @PathVariable UUID resourceId, @Valid @RequestBody BlockRequest body) {
        ReservationView created = reservations.block(clubId, user.userId(), resourceId,
                new ReservationService.NewBlock(body.startsAt(), body.endsAt(), body.memo(),
                        body.cancelReservationIds() == null ? Set.of() : body.cancelReservationIds()));
        return ResponseEntity.created(URI.create(
                "/clubs/" + clubId + "/resources/" + resourceId + "/blocks/" + created.reservationId())).body(created);
    }

    @DeleteMapping("/clubs/{clubId}/resources/{resourceId}/blocks/{reservationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unblockTime(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID resourceId,
            @PathVariable UUID reservationId) {
        reservations.unblock(clubId, user.userId(), resourceId, reservationId);
    }

    /** 끝나지 않은 차단 (예약 승인 권한자) */
    @GetMapping("/clubs/{clubId}/resources/{resourceId}/blocks")
    ReservationList listBlocks(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID resourceId) {
        return maintenance.blocks(clubId, user.userId(), resourceId);
    }

    /** 점검 켜기 · 고치기. 겹치는 예약이 있으면 차단과 같은 409 뒤 확인한 목록을 다시 보낸다 */
    @PutMapping("/clubs/{clubId}/resources/{resourceId}/maintenance")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void putMaintenance(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID resourceId,
            @Valid @RequestBody MaintenanceRequest body) {
        maintenance.put(clubId, user.userId(), resourceId, body.reason(), body.endsOn(),
                body.cancelReservationIds() == null ? Set.of() : body.cancelReservationIds());
    }

    @DeleteMapping("/clubs/{clubId}/resources/{resourceId}/maintenance")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void endMaintenance(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID resourceId) {
        maintenance.end(clubId, user.userId(), resourceId);
    }

    /**
     * 이름은 NFC · 앞뒤 공백 정리 뒤 1~30자, 제어 문자 없음. 최대 시간을 비우면 제한 없음.
     * {@code noticeConsentRequired}를 안 보내면(이전 앱) 고칠 때 지금 값을 지킨다. 주의사항이 비면 꺼진다.
     * {@code openHours}도 안 보내면 지금 값이고, 제한을 없애려면 0과 24를 보낸다.
     * {@code opening}도 안 보내면 지금 값이고, 요일을 비워 보내면 매일 하루씩이다. 매주면 {@code bookingWindowDays}는 7부터
     */
    record ResourceRequest(@NotNull @Pattern(regexp = "[^\\p{Cntrl}]{1,30}") @CleanText String name,
            @Nullable @Size(max = 500) @CleanText String notice,
            @Nullable @Min(1) @Max(999) Integer capacity,
            @NotNull ApprovalMode approvalMode,
            @NotNull @Min(1) @Max(365) Integer bookingWindowDays,
            @Nullable @Min(1) @Max(24) Integer maxHours,
            boolean returnRecordEnabled,
            @Nullable Boolean noticeConsentRequired,
            @Nullable @Valid OpenHoursRequest openHours,
            @Nullable @Valid OpeningRequest opening) {

        ResourceRequest {
            name = ProfileText.clean(name);
            notice = ProfileText.clean(notice);
        }

        ResourceService.Input input() {
            return new ResourceService.Input(name, notice, capacity, approvalMode, bookingWindowDays, maxHours,
                    returnRecordEnabled, noticeConsentRequired, openHours == null ? null
                            : new ResourceService.OpenHours(openHours.openHour(), openHours.closeHour()),
                    opening == null ? null : new ResourceService.Opening(opening.weekday()));
        }
    }

    /** 예약이 열리는 요일, 1(월) ~ 7(일). 비면 매일 */
    record OpeningRequest(@Nullable @Min(1) @Max(7) Integer weekday) {
    }

    /** 서울 시각. {@code closeHour}가 더 이르면 다음 날까지 (18 ~ 2). 같으면 안 된다 */
    record OpenHoursRequest(@NotNull @Min(0) @Max(23) Integer openHour, @NotNull @Min(1) @Max(24) Integer closeHour) {
    }

    /** {@code shareReason}이 참일 때만 신청자에게 보인다. 빠지면 예약 승인 권한자만 본다 */
    record ReservationRejectRequest(@Nullable @Size(max = 200) @CleanText String reason,
            @Nullable Boolean shareReason) {

        ReservationRejectRequest {
            reason = ProfileText.clean(reason);
        }
    }

    /** {@code reason}은 부원 모두에게 보인다. {@code endsOn}(서울 날짜)의 24시까지 */
    record MaintenanceRequest(@NotNull @Size(min = 1, max = 50) @CleanText String reason, @NotNull LocalDate endsOn,
            @Nullable @Size(max = 200) Set<UUID> cancelReservationIds) {

        MaintenanceRequest {
            reason = ProfileText.clean(reason);
        }
    }

    /**
     * {@code ownerId}는 대리 예약(예약 승인 권한자만). {@code memo}는 부원 모두에게 보이는 예약 제목.
     * {@code agreedNoticeHash}는 동의한 주의사항의 {@link ResourceView#noticeHash()}, {@code openToShare}는 함께 써도 된다는 표시
     */
    record ReservationRequest(@NotNull UUID resourceId, @NotNull Instant startsAt, @NotNull Instant endsAt,
            @Nullable @Size(max = 100) @CleanText String memo, @Nullable UUID ownerId,
            @Nullable @Size(max = 20) Set<UUID> participantIds,
            @Nullable @Size(max = 64) String agreedNoticeHash, @Nullable Boolean openToShare) {

        ReservationRequest {
            memo = ProfileText.clean(memo);
        }
    }

    /** 메시지 · 사진 중 하나는 있어야 한다. 사진은 보낸 순서대로, 최대 10장 · 중복 없음 */
    record ReturnRequest(@Nullable @Size(max = 500) String message,
            @NotNull @Size(max = 10) @UniqueElements List<@NotNull UUID> photoIds) {

        ReturnRequest {
            message = ProfileText.clean(message);
        }
    }

    record OwnerRequest(@NotNull UUID userId) {
    }

    /** {@code cancelReservationIds}: 앞 409 응답에서 확인한 겹치는 예약 (취소된다) */
    record BlockRequest(@NotNull Instant startsAt, @NotNull Instant endsAt, @Nullable @Size(max = 100) @CleanText String memo,
            @Nullable @Size(max = 200) Set<UUID> cancelReservationIds) {

        BlockRequest {
            memo = ProfileText.clean(memo);
        }
    }
}
