import { keepPreviousData, useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import { apiError } from '../api/errors';
import type { components } from '../api/schema';
import type { Region } from './codes';

export type ClubPreview = components['schemas']['ClubPreview'];
export type ClubSummary = components['schemas']['ClubSummary'];
export type MyClub = components['schemas']['MyClub'];
export type Member = components['schemas']['Member'];
export type School = components['schemas']['SchoolItem'];
export type CreateClubRequest = components['schemas']['CreateClubRequest'];
export type ApplyRequest = components['schemas']['ApplyRequest'];

/**
 * 질의 키. 동아리 한 곳의 쓰기는 ['club', clubId] 앞머리 전체와 내 동아리 목록을 무효화한다
 * (동아리 한 곳의 목록들은 작아서 다 다시 읽어도 싸다).
 */
export const keys = {
  search: (filter: SearchFilter) => ['clubs', filter] as const,
  schools: (q: string) => ['schools', q] as const,
  myClubs: ['me', 'clubs'] as const,
  club: (clubId: string) => ['club', clubId] as const,
  members: (clubId: string) => ['club', clubId, 'members'] as const,
};

export type SearchFilter = { q: string; school?: School; region?: Region };

/** openapi-fetch 결과에서 본문을 꺼내고, 실패면 ApiError로 던진다 */
async function unwrap<T>(call: Promise<{ data?: T; error?: unknown; response: Response }>): Promise<T> {
  const { data, error, response } = await call;
  if (!response.ok) {
    throw apiError(error, response);
  }
  return data as T;
}

export function useClubSearch(filter: SearchFilter) {
  return useInfiniteQuery({
    queryKey: keys.search(filter),
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) =>
      unwrap(
        api.GET('/clubs', {
          params: {
            query: {
              q: filter.q || undefined,
              school: filter.school?.schoolId,
              region: filter.region,
              cursor: pageParam,
            },
          },
        }),
      ),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
    placeholderData: keepPreviousData,
  });
}

export function useSchools(q: string) {
  return useQuery({
    queryKey: keys.schools(q),
    queryFn: () => unwrap(api.GET('/schools', { params: { query: { q } } })),
    enabled: q.trim().length > 0,
    placeholderData: keepPreviousData,
    staleTime: 10 * 60_000,
  });
}

export function useClub(clubId: string | undefined) {
  return useQuery({
    queryKey: keys.club(clubId ?? ''),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}', { params: { path: { clubId: clubId! } } })),
    enabled: !!clubId,
  });
}

export function useMyClubs(enabled: boolean) {
  return useQuery({
    queryKey: keys.myClubs,
    queryFn: () => unwrap(api.GET('/me/clubs')),
    enabled,
  });
}

export function useMembers(clubId: string) {
  return useQuery({
    queryKey: keys.members(clubId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/members', { params: { path: { clubId } } })),
  });
}

/** 동아리 한 곳을 바꾼 뒤 */
export function useInvalidateClub() {
  const client = useQueryClient();
  return (clubId: string) =>
    Promise.all([
      client.invalidateQueries({ queryKey: keys.club(clubId) }),
      client.invalidateQueries({ queryKey: keys.myClubs }),
    ]);
}

export function useCreateClub() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (body: CreateClubRequest) => unwrap(api.POST('/clubs', { body })),
    onSuccess: () =>
      Promise.all([
        client.invalidateQueries({ queryKey: ['clubs'] }),
        client.invalidateQueries({ queryKey: keys.myClubs }),
      ]),
  });
}

export function useApply(clubId: string) {
  const invalidate = useInvalidateClub();
  return useMutation({
    mutationFn: (body: ApplyRequest) =>
      unwrap(api.POST('/clubs/{clubId}/applications', { params: { path: { clubId } }, body })),
    onSuccess: () => invalidate(clubId),
  });
}

export function useCancelApplication(clubId: string) {
  const invalidate = useInvalidateClub();
  return useMutation({
    mutationFn: () =>
      unwrap(api.DELETE('/clubs/{clubId}/applications/me', { params: { path: { clubId } } })),
    onSuccess: () => invalidate(clubId),
  });
}

export function useLeave(clubId: string) {
  const invalidate = useInvalidateClub();
  return useMutation({
    mutationFn: () => unwrap(api.DELETE('/clubs/{clubId}/members/me', { params: { path: { clubId } } })),
    onSuccess: () => invalidate(clubId),
  });
}

export function useUpdateMyClubProfile(clubId: string) {
  const invalidate = useInvalidateClub();
  return useMutation({
    mutationFn: (body: { nickname?: string; bio?: string }) =>
      unwrap(api.PUT('/clubs/{clubId}/members/me/profile', { params: { path: { clubId } }, body })),
    onSuccess: () => invalidate(clubId),
  });
}

/** 관리 화면 입구를 보일지 (서버가 매 요청 다시 검사한다) */
export function canManage(club: ClubPreview | undefined): boolean {
  const my = club?.myMembership;
  if (my?.status !== 'ACTIVE') return false;
  return my.owner || !!my.permissions?.some((p) => p === 'MEMBER_MANAGE' || p === 'CLUB_MANAGE');
}
