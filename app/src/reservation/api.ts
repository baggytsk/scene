import { useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import type { components } from '../api/schema';
import { keys as clubKeys, unwrap, useClubWrite } from '../club/api';

export type Resource = components['schemas']['ResourceView'];
export type Reservation = components['schemas']['ReservationView'];
export type ReservationDetail = components['schemas']['ReservationDetail'];
export type Upcoming = components['schemas']['UpcomingReservation'];
export type ReservationRequest = components['schemas']['ReservationRequest'];

/** 동아리 안 질의는 모두 ['club', clubId] 아래 → 동아리 쓰기 무효화가 그대로 덮는다 */
export const reservationKeys = {
  resources: (clubId: string) => ['club', clubId, 'resources'] as const,
  timetable: (clubId: string, resourceId: string, monday: string) =>
    ['club', clubId, 'timetable', resourceId, monday] as const,
  reservation: (clubId: string, reservationId: string) => ['club', clubId, 'reservation', reservationId] as const,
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
