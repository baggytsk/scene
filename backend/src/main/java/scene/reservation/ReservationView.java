package scene.reservation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * 예약 한 건 (시간표 · 응답 공통). 차단 시간은 {@code owner}가 비어 있다. 정기 회차는 {@code recurrenceId}가 있다.
 * {@code memo}는 부원 모두에게 보이는 예약 제목, {@code openToShare}는 함께 써도 된다는 표시(겹치는 예약은 그대로 막는다).
 * {@code maintenance}는 점검으로 막은 차단. {@code rejectReason}은 볼 수 있는 사람에게만 채운다
 * ({@link ReservationStore.Row#withRejectReason}).
 * 시각은 UTC로 나가고, 앱은 서울 시각으로 보인다 (ADR-009).
 */
public record ReservationView(UUID reservationId, UUID resourceId, ReservationKind kind, ReservationStatus status,
        Instant startsAt, Instant endsAt, @Nullable String memo, @Nullable ReservationOwner owner,
        @Nullable EndReason endReason, @Nullable UUID recurrenceId, List<ReservationOwner> participants,
        boolean mine, boolean openToShare, boolean maintenance, @Nullable String rejectReason) {

    ReservationView withParticipants(List<ReservationOwner> people) {
        return new ReservationView(reservationId, resourceId, kind, status, startsAt, endsAt, memo, owner, endReason,
                recurrenceId, List.copyOf(people), mine, openToShare, maintenance, rejectReason);
    }

    ReservationView withRejectReason(@Nullable String reason) {
        return new ReservationView(reservationId, resourceId, kind, status, startsAt, endsAt, memo, owner, endReason,
                recurrenceId, participants, mine, openToShare, maintenance, reason);
    }

    /** 담당자 · 함께하는 사람. 닉네임은 동아리 닉네임, 없으면 전역 닉네임 */
    public record ReservationOwner(UUID userId, @Nullable String nickname) {
    }
}
