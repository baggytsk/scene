import { useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import type { components } from '../api/schema';
import { keys as clubKeys, unwrap, useClubWrite } from '../club/api';

export type Resource = components['schemas']['ResourceView'];
export type Reservation = components['schemas']['ReservationView'];
export type ReservationDetail = components['schemas']['ReservationDetail'];
export type Upcoming = components['schemas']['UpcomingReservation'];
export type ReservationRequest = components['schemas']['ReservationRequest'];
export type Recurrence = components['schemas']['RecurringReservationView'];
export type NewRecurrence = components['schemas']['NewRecurrenceRequest'];
export type RecurrenceUpdate = components['schemas']['RecurrenceUpdateRequest'];
export type ResourceRequest = components['schemas']['ResourceRequest'];
export type ReturnRequest = components['schemas']['ReturnRequest'];
export type ReturnState = components['schemas']['ReturnItem']['state'];
export type BlockRequest = components['schemas']['BlockRequest'];

/** 동아리 안 질의는 모두 ['club', clubId] 아래 → 동아리 쓰기 무효화가 그대로 덮는다 */
export const reservationKeys = {
  resources: (clubId: string) => ['club', clubId, 'resources'] as const,
  timetable: (clubId: string, resourceId: string, monday: string) =>
    ['club', clubId, 'timetable', resourceId, monday] as const,
  reservation: (clubId: string, reservationId: string) => ['club', clubId, 'reservation', reservationId] as const,
  pending: (clubId: string) => ['club', clubId, 'reservations', 'pending'] as const,
  returns: (clubId: string) => ['club', clubId, 'reservations', 'returns'] as const,
  recurring: (clubId: string) => ['club', clubId, 'recurring'] as const,
  mine: clubKeys.myReservations,
};

export function useResources(clubId: string | undefined) {
  return useQuery({
    queryKey: reservationKeys.resources(clubId ?? ''),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/resources', { params: { path: { clubId: clubId! } } })),
    enabled: !!clubId,
  });
}

/** 그 주(월~일)를 한 번에 읽는다 */
export function useTimetable(clubId: string, resourceId: string, monday: string, sunday: string) {
  return useQuery({
    queryKey: reservationKeys.timetable(clubId, resourceId, monday),
    queryFn: () =>
      unwrap(
        api.GET('/clubs/{clubId}/resources/{resourceId}/timetable', {
          params: { path: { clubId, resourceId }, query: { from: monday, to: sunday } },
        }),
      ),
  });
}

export function useReservation(clubId: string, reservationId: string) {
  return useQuery({
    queryKey: reservationKeys.reservation(clubId, reservationId),
    queryFn: () =>
      unwrap(
        api.GET('/clubs/{clubId}/reservations/{reservationId}', { params: { path: { clubId, reservationId } } }),
      ),
    retry: false,
  });
}

/** 내 다가오는 일정 (모든 동아리, 확정 + 시작 전 대기) */
export function useMyReservations(enabled: boolean) {
  return useQuery({
    queryKey: reservationKeys.mine,
    queryFn: () => unwrap(api.GET('/me/reservations')),
    enabled,
  });
}

export function useReserve(clubId: string) {
  return useClubWrite(clubId, (body: ReservationRequest) =>
    unwrap(api.POST('/clubs/{clubId}/reservations', { params: { path: { clubId } }, body })),
  );
}

export function useCancelReservation(clubId: string) {
  return useClubWrite(clubId, (reservationId: string) =>
    unwrap(api.POST('/clubs/{clubId}/reservations/{reservationId}/cancel', { params: { path: { clubId, reservationId } } })),
  );
}

export function useLeaveReservation(clubId: string) {
  return useClubWrite(clubId, (reservationId: string) =>
    unwrap(
      api.DELETE('/clubs/{clubId}/reservations/{reservationId}/participants/me', {
        params: { path: { clubId, reservationId } },
      }),
    ),
  );
}

/** 사용 후 기록 남기기 · 고치기 (통째로) */
export function useWriteReturn(clubId: string) {
  return useClubWrite(clubId, ({ reservationId, body }: { reservationId: string; body: ReturnRequest }) =>
    unwrap(api.PUT('/clubs/{clubId}/reservations/{reservationId}/return', { params: { path: { clubId, reservationId } }, body })),
  );
}

/* ---- 예약 승인 권한자 ---- */

/** 최근 7일에 끝난 예약의 사용 후 기록 상태 + 확인 전 기록 */
export function useReturns(clubId: string, enabled: boolean) {
  return useQuery({
    queryKey: reservationKeys.returns(clubId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/reservation-returns', { params: { path: { clubId } } })),
    enabled,
  });
}

export function useConfirmReturn(clubId: string) {
  return useClubWrite(clubId, (reservationId: string) =>
    unwrap(api.POST('/clubs/{clubId}/reservations/{reservationId}/return/confirm', { params: { path: { clubId, reservationId } } })),
  );
}

/** 승인 대기 (시작 순). 권한이 없으면 읽지 않는다 */
export function usePendingReservations(clubId: string, enabled: boolean) {
  return useQuery({
    queryKey: reservationKeys.pending(clubId),
    queryFn: () =>
      unwrap(api.GET('/clubs/{clubId}/reservations', { params: { path: { clubId }, query: { status: 'PENDING' } } })),
    enabled,
  });
}

export function useApproveReservation(clubId: string) {
  return useClubWrite(clubId, (reservationId: string) =>
    unwrap(api.POST('/clubs/{clubId}/reservations/{reservationId}/approve', { params: { path: { clubId, reservationId } } })),
  );
}

/** 거절 사유는 받지 않는다 (신청자에게 보이지 않음, push.md) */
export function useRejectReservation(clubId: string) {
  return useClubWrite(clubId, (reservationId: string) =>
    unwrap(api.POST('/clubs/{clubId}/reservations/{reservationId}/reject', { params: { path: { clubId, reservationId } } })),
  );
}

export function useChangeReservationOwner(clubId: string) {
  return useClubWrite(clubId, ({ reservationId, userId }: { reservationId: string; userId: string }) =>
    unwrap(
      api.PUT('/clubs/{clubId}/reservations/{reservationId}/owner', {
        params: { path: { clubId, reservationId } },
        body: { userId },
      }),
    ),
  );
}

export function useBlock(clubId: string, resourceId: string) {
  return useClubWrite(clubId, (body: BlockRequest) =>
    unwrap(api.POST('/clubs/{clubId}/resources/{resourceId}/blocks', { params: { path: { clubId, resourceId } }, body })),
  );
}

export function useDeleteBlock(clubId: string) {
  return useClubWrite(clubId, ({ resourceId, reservationId }: { resourceId: string; reservationId: string }) =>
    unwrap(
      api.DELETE('/clubs/{clubId}/resources/{resourceId}/blocks/{reservationId}', {
        params: { path: { clubId, resourceId, reservationId } },
      }),
    ),
  );
}

export function useRecurrences(clubId: string, enabled: boolean) {
  return useQuery({
    queryKey: reservationKeys.recurring(clubId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/recurring-reservations', { params: { path: { clubId } } })),
    enabled,
  });
}

export function useCreateRecurrence(clubId: string) {
  return useClubWrite(clubId, (body: NewRecurrence) =>
    unwrap(api.POST('/clubs/{clubId}/recurring-reservations', { params: { path: { clubId } }, body })),
  );
}

export function useUpdateRecurrence(clubId: string, recurrenceId: string) {
  return useClubWrite(clubId, (body: RecurrenceUpdate) =>
    unwrap(
      api.PUT('/clubs/{clubId}/recurring-reservations/{recurrenceId}', {
        params: { path: { clubId, recurrenceId } },
        body,
      }),
    ),
  );
}

export function useCancelRecurrence(clubId: string) {
  return useClubWrite(clubId, (recurrenceId: string) =>
    unwrap(
      api.DELETE('/clubs/{clubId}/recurring-reservations/{recurrenceId}', { params: { path: { clubId, recurrenceId } } }),
    ),
  );
}

/* ---- 공간 관리 ---- */

/** resourceId가 있으면 고치기, 없으면 만들기 */
export function useSaveResource(clubId: string) {
  return useClubWrite(clubId, ({ resourceId, body }: { resourceId?: string; body: ResourceRequest }) =>
    resourceId
      ? unwrap(api.PUT('/clubs/{clubId}/resources/{resourceId}', { params: { path: { clubId, resourceId } }, body }))
      : unwrap(api.POST('/clubs/{clubId}/resources', { params: { path: { clubId } }, body })),
  );
}

export function useDeleteResource(clubId: string) {
  return useClubWrite(clubId, (resourceId: string) =>
    unwrap(api.DELETE('/clubs/{clubId}/resources/{resourceId}', { params: { path: { clubId, resourceId } } })),
  );
}
