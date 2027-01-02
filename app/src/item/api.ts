import { useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import type { components } from '../api/schema';
import { unwrap, useClubWrite } from '../club/api';

export type Item = components['schemas']['ItemView'];
export type ItemRequest = components['schemas']['ItemRequest'];
export type Loan = components['schemas']['ItemReservationView'];
export type LoanRequest = components['schemas']['ItemReservationRequest'];

/** 모두 ['club', clubId] 아래 → 동아리 쓰기 무효화가 그대로 덮는다. 승인 · 거절 · 취소는 reservation/api의 것을 함께 쓴다 */
const itemKeys = {
  items: (clubId: string) => ['club', clubId, 'items'] as const,
  item: (clubId: string, itemId: string) => ['club', clubId, 'items', itemId] as const,
  loans: (clubId: string) => ['club', clubId, 'item-loans'] as const,
  ended: (clubId: string) => ['club', clubId, 'item-loans', 'mine'] as const,
  loan: (clubId: string, reservationId: string) => ['club', clubId, 'item-loans', reservationId] as const,
};

/** 물품 전부 + 내가 신청했거나 빌린 것 */
export function useItems(clubId: string, enabled = true) {
  return useQuery({
    queryKey: itemKeys.items(clubId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/items', { params: { path: { clubId } } })),
    enabled,
  });
}

export function useReorderItems(clubId: string) {
  return useClubWrite(clubId, (itemIds: string[]) => unwrap<unknown>(api.PUT('/clubs/{clubId}/items/order', { params: { path: { clubId } }, body: { itemIds } })));
}

/** 물품 하나 + 앞으로의 예약 */
export function useItem(clubId: string, itemId: string) {
  return useQuery({
    queryKey: itemKeys.item(clubId, itemId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/items/{itemId}', { params: { path: { clubId, itemId } } })),
    retry: false,
  });
}

/** 예약 승인 권한자: 승인 대기 · 대여 중 · 반납 늦음 */
export function useLoans(clubId: string, enabled: boolean) {
  return useQuery({
    queryKey: itemKeys.loans(clubId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/item-reservations', { params: { path: { clubId } } })),
    enabled,
  });
}

/** 끝난 내 대여(반납, 거절, 취소) 90일, 늦게 끝난 순. 앞 서버에는 없어 실패하면 그 부분만 숨긴다 */
export function useEndedLoans(clubId: string, enabled = true) {
  return useQuery({
    queryKey: itemKeys.ended(clubId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/item-reservations/mine', { params: { path: { clubId } } })),
    enabled,
    retry: false,
  });
}

export function useLoan(clubId: string, reservationId: string) {
  return useQuery({
    queryKey: itemKeys.loan(clubId, reservationId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/item-reservations/{reservationId}', { params: { path: { clubId, reservationId } } })),
    retry: false,
  });
}

export function useBorrow(clubId: string, itemId: string) {
  return useClubWrite(clubId, (body: LoanRequest) =>
    unwrap(api.POST('/clubs/{clubId}/items/{itemId}/reservations', { params: { path: { clubId, itemId } }, body })),
  );
}

export function useReturnItem(clubId: string) {
  return useClubWrite(clubId, (reservationId: string) =>
    unwrap(api.POST('/clubs/{clubId}/item-reservations/{reservationId}/return', { params: { path: { clubId, reservationId } } })),
  );
}

/** itemId가 있으면 고치기, 없으면 만들기 */
export function useSaveItem(clubId: string) {
  return useClubWrite(clubId, async ({ itemId, body }: { itemId?: string; body: ItemRequest }) => {
    if (itemId) {
      await unwrap(api.PUT('/clubs/{clubId}/items/{itemId}', { params: { path: { clubId, itemId } }, body }));
    } else {
      await unwrap(api.POST('/clubs/{clubId}/items', { params: { path: { clubId } }, body }));
    }
  });
}

export function useDeleteItem(clubId: string) {
  return useClubWrite(clubId, (itemId: string) =>
    unwrap(api.DELETE('/clubs/{clubId}/items/{itemId}', { params: { path: { clubId, itemId } } })),
  );
}
