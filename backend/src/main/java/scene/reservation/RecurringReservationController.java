package scene.reservation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import scene.common.moderation.CleanText;
import scene.common.security.SceneAuthentication;
import scene.user.ProfileText;

/**
 * 정기 예약 (FN-13). 겹치는 회차가 있으면 409 {@code RECURRENCE_OVERLAPS} + {@code occurrences},
 * 그 날짜를 {@code skipDates}로 다시 보내면 그 회차를 건너뛰고 만든다
 */
@RestController
class RecurringReservationController {

    private final RecurringReservationService recurring;

    RecurringReservationController(RecurringReservationService recurring) {
        this.recurring = recurring;
    }

    @GetMapping("/clubs/{clubId}/recurring-reservations")
    RecurringReservationList listRecurring(SceneAuthentication user, @PathVariable UUID clubId) {
        return recurring.list(clubId, user.userId());
    }

    @PostMapping("/clubs/{clubId}/recurring-reservations")
    ResponseEntity<RecurringReservationView> createRecurring(SceneAuthentication user, @PathVariable UUID clubId,
            @Valid @RequestBody NewRecurrenceRequest body) {
        RecurringReservationView created = recurring.create(clubId, user.userId(),
                new RecurringReservationService.NewRecurrence(body.resourceId(), body.name(), body.schedule(),
                        body.startsOn(), body.endsOn(), body.ownerId(), skip(body.skipDates()),
                        body.participantIds() == null ? Set.of() : body.participantIds()));
        return ResponseEntity.created(
                URI.create("/clubs/" + clubId + "/recurring-reservations/" + created.recurrenceId())).body(created);
    }

    /** 통째로 바꾼다. 시작 전 회차에만 적용 */
    @PutMapping("/clubs/{clubId}/recurring-reservations/{recurrenceId}")
    RecurringReservationView updateRecurring(SceneAuthentication user, @PathVariable UUID clubId,
            @PathVariable UUID recurrenceId, @Valid @RequestBody RecurrenceUpdateRequest body) {
        return recurring.update(clubId, user.userId(), recurrenceId,
                new RecurringReservationService.RecurrenceUpdate(body.name(), body.schedule(), body.endsOn(),
                        body.ownerId(), skip(body.skipDates()), body.participantIds()));
    }

    /** 남은 회차 취소 */
    @DeleteMapping("/clubs/{clubId}/recurring-reservations/{recurrenceId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancelRecurring(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID recurrenceId) {
        recurring.cancel(clubId, user.userId(), recurrenceId);
    }

    private static Set<LocalDate> skip(@Nullable Set<LocalDate> dates) {
        return dates == null ? Set.of() : dates;
    }

    /** 요일 1(월) ~ 7(일), 시각은 서울 기준 시작 0~23 · 끝 1~24, 기간은 최대 6개월 */
    record NewRecurrenceRequest(@NotNull UUID resourceId, @NotNull @CleanText @Pattern(regexp = "[^\\p{Cntrl}]{1,30}") String name,
            @NotNull @Min(1) @Max(7) Integer weekday, @NotNull @Min(0) @Max(23) Integer startHour,
            @NotNull @Min(1) @Max(24) Integer endHour, @NotNull LocalDate startsOn, @NotNull LocalDate endsOn,
            @Nullable UUID ownerId, @Nullable @Size(max = 30) Set<LocalDate> skipDates,
            @Nullable @Size(max = 20) Set<UUID> participantIds) {

        NewRecurrenceRequest {
            name = ProfileText.clean(name);
        }

        RecurringReservationService.Schedule schedule() {
            return new RecurringReservationService.Schedule(weekday, startHour, endHour);
        }
    }

    /** {@code participantIds}를 안 보내면(이전 앱) 함께 쓰는 부원은 그대로, 빈 목록이면 모두 뺀다 */
    record RecurrenceUpdateRequest(@NotNull @CleanText @Pattern(regexp = "[^\\p{Cntrl}]{1,30}") String name,
            @NotNull @Min(1) @Max(7) Integer weekday, @NotNull @Min(0) @Max(23) Integer startHour,
            @NotNull @Min(1) @Max(24) Integer endHour, @NotNull LocalDate endsOn, @NotNull UUID ownerId,
            @Nullable @Size(max = 30) Set<LocalDate> skipDates,
            @Nullable @Size(max = 20) Set<UUID> participantIds) {

        RecurrenceUpdateRequest {
            name = ProfileText.clean(name);
        }

        RecurringReservationService.Schedule schedule() {
            return new RecurringReservationService.Schedule(weekday, startHour, endHour);
        }
    }
}
