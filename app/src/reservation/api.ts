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
export type MaintenanceRequest = components['schemas']['MaintenanceRequest'];
export type ReservationRecord = components['schemas']['ReservationRecord'];
export type FreeSlot = components['schemas']['FreeSlot'];
/** 내 예약의 탭: 다가오는 · 지난 · 거절, 취소 */
export type MineType = 'UPCOMING' | 'PAST' | 'ENDED';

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
  records: (clubId: string, type: MineType) => ['club', clubId, 'reservations', 'mine', type] as const,
  decisions: (clubId: string) => ['club', clubId, 'reservations', 'decisions'] as const,
  today: (clubId: string) => ['club', clubId, 'reservations', 'today'] as const,
  blocks: (clubId: string, resourceId: string) => ['club', clubId, 'resources', resourceId, 'blocks'] as const,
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

/* ---- 앞 서버에는 없는 조회. 실패하면 화면이 그 부분만 숨기므로 다시 묻지 않는다 ---- */

/** 이 동아리의 내 예약 */
export function useMyRecords(clubId: string, type: MineType, enabled = true) {
  return useQuery({
    queryKey: reservationKeys.records(clubId, type),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/reservations/mine', { params: { path: { clubId }, query: { type } } })),
    enabled,
    retry: false,
  });
}

/** 오늘 걸친 확정 예약 전부 */
export function useTodayReservations(clubId: string, enabled = true) {
  return useQuery({
    queryKey: reservationKeys.today(clubId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/reservations/today', { params: { path: { clubId } } })),
    enabled,
    retry: false,
  });
}

export function useFreeSlots(clubId: string, want: { resourceId: string; startsAt: string; hours: number }) {
  return useQuery({
    queryKey: ['club', clubId, 'free-slots', want.resourceId, want.startsAt, want.hours] as const,
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/free-slots', { params: { path: { clubId }, query: want } })),
    retry: false,
  });
}

/** 최근 90일에 함께한 부원의 회원 번호 (최근 순) */
export function useRecentPartners(clubId: string, enabled: boolean) {
  return useQuery({
    queryKey: ['club', clubId, 'recent-partners'] as const,
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/members/recent-partners', { params: { path: { clubId } } })),
    enabled,
    retry: false,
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

/** 사유는 늘 신청자에게 전달한다 */
/** 사유가 없으면 본문 없이 보낸다: 앞 서버는 본문을 모른다 */
export function useRejectReservation(clubId: string) {
  return useClubWrite(clubId, ({ reservationId, reason }: { reservationId: string; reason?: string }) =>
    unwrap(api.POST('/clubs/{clubId}/reservations/{reservationId}/reject', { params: { path: { clubId, reservationId } }, body: reason ? { reason, shareReason: true } : undefined })),
  );
}

export function useDeleteRejectReason(clubId: string) {
  return useClubWrite(clubId, (reservationId: string) =>
    unwrap(api.DELETE('/clubs/{clubId}/reservations/{reservationId}/reject-reason', { params: { path: { clubId, reservationId } } })),
  );
}

/** 최근 7일에 승인하거나 거절한 예약 */
export function useRecentDecisions(clubId: string, enabled: boolean) {
  return useQuery({
    queryKey: reservationKeys.decisions(clubId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/reservations/recent-decisions', { params: { path: { clubId } } })),
    enabled,
    retry: false,
  });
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

/** 끝나지 않은 차단 (점검은 공간에 따로 실린다) */
export function useBlocks(clubId: string, resourceId: string, enabled: boolean) {
  return useQuery({
    queryKey: reservationKeys.blocks(clubId, resourceId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/resources/{resourceId}/blocks', { params: { path: { clubId, resourceId } } })),
    enabled,
    retry: false,
  });
}

/** 점검 켜기 · 고치기 */
export function useSaveMaintenance(clubId: string, resourceId: string) {
  return useClubWrite(clubId, (body: MaintenanceRequest) =>
    unwrap<unknown>(api.PUT('/clubs/{clubId}/resources/{resourceId}/maintenance', { params: { path: { clubId, resourceId } }, body })),
  );
}

export function useEndMaintenance(clubId: string, resourceId: string) {
  return useClubWrite(clubId, () =>
    unwrap<unknown>(api.DELETE('/clubs/{clubId}/resources/{resourceId}/maintenance', { params: { path: { clubId, resourceId } } })),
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

export function useReorderResources(clubId: string) {
  return useClubWrite(clubId, (resourceIds: string[]) => unwrap<unknown>(api.PUT('/clubs/{clubId}/resources/order', { params: { path: { clubId } }, body: { resourceIds } })));
}

export function useDeleteResource(clubId: string) {
  return useClubWrite(clubId, (resourceId: string) =>
    unwrap(api.DELETE('/clubs/{clubId}/resources/{resourceId}', { params: { path: { clubId, resourceId } } })),
  );
}
