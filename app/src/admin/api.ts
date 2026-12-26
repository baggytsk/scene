import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import type { components } from '../api/schema';
import { unwrap } from '../club/api';

export type ServiceAdminItem = components['schemas']['ServiceAdminItem'];
export type WeeklyNumbers = components['schemas']['WeeklyNumbers'];

const keys = {
  admins: ['admin', 'admins'] as const,
  candidate: (nickname: string) => ['admin', 'admins', 'candidate', nickname] as const,
  recovery: (clubId: string) => ['admin', 'owner-recovery', clubId] as const,
  clubName: (clubId: string) => ['admin', 'club-name', clubId] as const,
  metrics: (week?: string) => ['admin', 'metrics', week] as const,
};

export function useOwnerRecovery(clubId: string, enabled: boolean) {
  return useQuery({
    queryKey: keys.recovery(clubId),
    enabled,
    // 고르는 사이 바뀌는 일이라 열 때마다 새로 읽는다
    staleTime: 0,
    queryFn: () => unwrap(api.GET('/admin/clubs/{clubId}/owner-recovery', { params: { path: { clubId } } })),
  });
}

export function useRecoverOwner(clubId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (body: components['schemas']['OwnerRecoveryRequest']) =>
      unwrap<unknown>(api.POST('/admin/clubs/{clubId}/owner-recovery', { params: { path: { clubId } }, body })),
    // 그새 바뀌어 거절됐을 때도 지금 소유자와 후보를 다시 읽는다
    onSettled: () => {
      void client.invalidateQueries({ queryKey: keys.recovery(clubId) });
      void client.invalidateQueries({ queryKey: ['clubs'] });
    },
  });
}

/** 지금 이름과 최근 바꾼 기록 5번 */
export function useClubNames(clubId: string, enabled: boolean) {
  return useQuery({
    queryKey: keys.clubName(clubId),
    enabled,
    staleTime: 0,
    queryFn: () => unwrap(api.GET('/admin/clubs/{clubId}/name', { params: { path: { clubId } } })),
  });
}

export function useForceClubName(clubId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (body: components['schemas']['ForceNameRequest']) =>
      unwrap<unknown>(api.PUT('/admin/clubs/{clubId}/name', { params: { path: { clubId } }, body })),
    // 그새 바뀌어 거절됐을 때도 지금 이름을 다시 읽는다
    onSettled: () => {
      for (const queryKey of [keys.clubName(clubId), keys.recovery(clubId), ['clubs'], ['club', clubId], ['me', 'clubs']]) void client.invalidateQueries({ queryKey });
    },
  });
}

export function useServiceAdmins(enabled: boolean) {
  return useQuery({ queryKey: keys.admins, enabled, queryFn: () => unwrap(api.GET('/admin/admins')) });
}

/** 닉네임이 정확히 같은 활동 회원 한 명 */
export function useAdminCandidate(nickname: string) {
  return useQuery({
    queryKey: keys.candidate(nickname),
    enabled: nickname !== '',
    retry: false,
    queryFn: () => unwrap(api.GET('/admin/admins/candidate', { params: { query: { nickname } } })),
  });
}

export function useAdminActions() {
  const client = useQueryClient();
  const onSettled = () => void client.invalidateQueries({ queryKey: keys.admins });
  return {
    grant: useMutation({ mutationFn: (userId: string) => unwrap<unknown>(api.POST('/admin/admins', { body: { userId } })), onSettled }),
    revoke: useMutation({
      mutationFn: (userId: string) => unwrap<unknown>(api.DELETE('/admin/admins/{userId}', { params: { path: { userId } } })),
      onSettled,
    }),
  };
}

/** week는 월요일. 비우면 이번 주 */
export function useWeeklyMetrics(week: string | undefined, enabled: boolean) {
  return useQuery({
    queryKey: keys.metrics(week),
    enabled,
    placeholderData: keepPreviousData,
    queryFn: () => unwrap(api.GET('/admin/metrics', { params: { query: { week } } })),
  });
}
