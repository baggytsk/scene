import { keepPreviousData, useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import { ApiError, apiError } from '../api/errors';
import type { components } from '../api/schema';
import { permissionCodes, type Permission, type Region } from './codes';

export type ClubPreview = components['schemas']['ClubPreview'];
export type ClubSummary = components['schemas']['ClubSummary'];
export type MyClub = components['schemas']['MyClub'];
export type Member = components['schemas']['Member'];
export type School = components['schemas']['SchoolItem'];
export type CreateClubRequest = components['schemas']['CreateClubRequest'];
export type ApplyRequest = components['schemas']['ApplyRequest'];
export type RoleItem = components['schemas']['RoleItem'];
export type Applicant = components['schemas']['Applicant'];
export type MemberRecord = components['schemas']['MemberRecord'];
export type RoleRecord = components['schemas']['RoleRecord'];
export type UpdateProfileRequest = components['schemas']['UpdateProfileRequest'];
export type JoinQuestion = components['schemas']['JoinQuestion'];
export type PracticeTime = components['schemas']['PracticeTime'];
export type JoinSettingsRequest = components['schemas']['JoinSettingsRequest'];
export type RoleRequest = components['schemas']['RoleRequest'];
type ManagerRequest = components['schemas']['ManagerRequest'];

/**
 * 질의 키. 동아리 한 곳의 쓰기는 ['club', clubId] 앞머리 전체와 내 동아리 목록을 무효화한다
 * (동아리 한 곳의 목록들은 작아서 다 다시 읽어도 싸다).
 */
export const keys = {
  search: (filter: SearchFilter) => ['clubs', filter] as const,
  schools: (q: string) => ['schools', q] as const,
  myClubs: ['me', 'clubs'] as const,
  myReservations: ['me', 'reservations'] as const,
  club: (clubId: string) => ['club', clubId] as const,
  members: (clubId: string) => ['club', clubId, 'members'] as const,
  roles: (clubId: string) => ['club', clubId, 'roles'] as const,
  applications: (clubId: string) => ['club', clubId, 'applications'] as const,
  questions: (clubId: string) => ['club', clubId, 'questions'] as const,
  myApplication: (clubId: string) => ['club', clubId, 'myApplication'] as const,
  past: (clubId: string) => ['club', clubId, 'past'] as const,
  history: (clubId: string, kind: 'members' | 'roles', userId?: string) => ['club', clubId, 'history', kind, userId ?? ''] as const,
};

export type SearchFilter = { q: string; school?: School; region?: Region };

/** openapi-fetch 결과에서 본문을 꺼내고, 실패면 ApiError로 던진다 */
export async function unwrap<T>(call: Promise<{ data?: T; error?: unknown; response: Response }>): Promise<T> {
  const { data, error, response } = await call;
  if (!response.ok) {
    throw apiError(error, response);
  }
  return data as T;
}

export function useClubSearch(filter: SearchFilter, enabled = true) {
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
    enabled,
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

/**
 * 이 서버가 거절 사유, 정기 예약의 부원, 예약 가능 시간, 물품 장소, 가입 질문, 카테고리, 지난 부원, 이름 바꾸기, 매니저를 아는가.
 * 새 글 수가 함께 생겨 그것으로 안다. 앞 서버로 되돌린 동안 새 칸과 들어가는 줄을 숨긴다 (보이면 적은 것이 말없이 사라진다)
 */
export function useKnowsNewFields(clubId: string, enabled = true) {
  return useMyClubs(enabled).data?.items?.find((c) => c.clubId === clubId)?.newPostCount !== undefined;
}

/** 이 서버가 예약이 열리는 방식을 아는가. 마지막 활동 시각이 함께 생겨 그것으로 안다. 까닭은 useKnowsNewFields와 같다 */
export function useKnowsOpening(clubId: string) {
  return useMyClubs(true).data?.items?.find((c) => c.clubId === clubId)?.lastActiveAt !== undefined;
}

/** invitable: 예약에 함께하는 사람으로 넣을 수 있는 부원만 (나를 차단한 사람은 빠진다) */
export function useMembers(clubId: string, invitable = false) {
  return useQuery({
    queryKey: invitable ? [...keys.members(clubId), 'invitable'] : keys.members(clubId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/members', { params: { path: { clubId }, query: { invitable: invitable || undefined } } })),
  });
}

/**
 * 동아리 한 곳을 바꾼 뒤. 나가기 · 강퇴 · 동아리 삭제도 서버가 예약을 정리하므로 내 다가오는 일정도 다시 읽는다
 */
export function useInvalidateClub() {
  const client = useQueryClient();
  return (clubId: string) =>
    Promise.all([
      client.invalidateQueries({ queryKey: keys.club(clubId) }),
      client.invalidateQueries({ queryKey: keys.myClubs }),
      client.invalidateQueries({ queryKey: keys.myReservations }),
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

/** 가입 질문. 바로 가입이거나 모집을 닫았으면 빈 목록 (부원 관리 권한자는 늘 다 본다) */
export function useJoinQuestions(clubId: string, enabled = true) {
  return useQuery({
    queryKey: keys.questions(clubId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/join-questions', { params: { path: { clubId } } })),
    enabled,
  });
}

export function useSaveJoinQuestions(clubId: string) {
  return useClubWrite(clubId, (questions: components['schemas']['JoinQuestionRequest'][]) =>
    unwrap(api.PUT('/clubs/{clubId}/join-questions', { params: { path: { clubId } }, body: { questions } })),
  );
}

/** 내가 낸 신청(답 포함)이나 90일 안에 거절된 신청 */
export function useMyApplication(clubId: string, enabled: boolean) {
  return useQuery({
    queryKey: keys.myApplication(clubId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/applications/me', { params: { path: { clubId } } })),
    enabled,
  });
}

/** 띄어쓰기 · 대소문자만 다른 같은 이름. 실패하면 조용히 넘어간다 (마지막 판정은 저장할 때 서버가) */
export function useNameCheck(name: string, schoolId?: string, exceptClubId?: string) {
  return useQuery({
    queryKey: ['clubs', 'name-check', name, schoolId, exceptClubId],
    queryFn: () => unwrap(api.GET('/clubs/name-check', { params: { query: { name, schoolId, exceptClubId } } })),
    enabled: name.length >= 2,
    retry: false,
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
    mutationFn: (body: { nickname?: string; bio?: string; photoId?: string; removePhoto?: boolean }) =>
      unwrap(api.PUT('/clubs/{clubId}/members/me/profile', { params: { path: { clubId } }, body })),
    onSuccess: () => invalidate(clubId),
  });
}

/** 관리 화면 입구를 보일지 (서버가 매 요청 다시 검사한다). 게시글 관리는 관리 화면에 할 일이 없어 뺀다 */
export function canManage(club: ClubPreview | undefined): boolean {
  const my = club?.myMembership;
  if (my?.status !== 'ACTIVE') return false;
  return (
    my.owner ||
    !!my.permissions?.some(
      (p) => p === 'MEMBER_MANAGE' || p === 'CLUB_MANAGE' || p === 'RESERVATION_APPROVE' || p === 'RESOURCE_MANAGE' || p === 'ITEM_MANAGE',
    )
  );
}

/** 내가 가진 권한. 소유자는 모든 권한 */
export function myPermissions(club: ClubPreview | undefined): Set<Permission> {
  const my = club?.myMembership;
  if (my?.status !== 'ACTIVE') return new Set();
  return new Set(my.owner ? permissionCodes : (my.permissions ?? []));
}

export function isOwner(club: ClubPreview | undefined): boolean {
  return club?.myMembership?.status === 'ACTIVE' && club.myMembership.owner;
}

/** 이 권한들이 모두 내게 있는지 (서버 규칙 B~D와 같은 기준, 고르기 전에 흐리게 할 때만 쓴다) */
export function covers(mine: Set<Permission>, wanted: readonly Permission[] | undefined): boolean {
  return (wanted ?? []).every((p) => mine.has(p));
}

/** 관리 화면은 권한이 있을 때만 읽는다 (enabled) */
export function useRoles(clubId: string, enabled = true) {
  return useQuery({
    queryKey: keys.roles(clubId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/roles', { params: { path: { clubId } } })),
    enabled,
  });
}

export function useApplicants(clubId: string, enabled = true) {
  return useQuery({
    queryKey: keys.applications(clubId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/applications', { params: { path: { clubId } } })),
    enabled,
  });
}

/** userId가 있으면 그 사람의 기록만 */
export function useMemberHistory(clubId: string, enabled: boolean, userId?: string) {
  return useInfiniteQuery({
    enabled,
    queryKey: keys.history(clubId, 'members', userId),
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) =>
      unwrap(api.GET('/clubs/{clubId}/history/members', { params: { path: { clubId }, query: { cursor: pageParam, userId } } })),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
  });
}

/** 나갔거나 내보내진 부원. 끝난 날 최근순 */
export function usePastMembers(clubId: string, enabled: boolean) {
  return useInfiniteQuery({
    queryKey: keys.past(clubId),
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) =>
      unwrap(api.GET('/clubs/{clubId}/members/past', { params: { path: { clubId }, query: { cursor: pageParam } } })),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
    enabled,
  });
}

export function useRoleHistory(clubId: string, enabled: boolean) {
  return useInfiniteQuery({
    enabled,
    queryKey: keys.history(clubId, 'roles'),
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) =>
      unwrap(api.GET('/clubs/{clubId}/history/roles', { params: { path: { clubId }, query: { cursor: pageParam } } })),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
  });
}

/**
 * 동아리 안 쓰기 하나: 끝나면 그 동아리의 질의 전체와 내 동아리 목록을 다시 읽는다.
 * 403 · 404도 다시 읽는다 (그 사이 권한이 바뀌었거나 부원 · 동아리가 사라짐)
 */
export function useClubWrite<V, R>(clubId: string, fn: (vars: V) => Promise<R>) {
  const invalidate = useInvalidateClub();
  return useMutation({
    mutationFn: fn,
    onSuccess: () => invalidate(clubId),
    onError: (e) => {
      if (e instanceof ApiError && (e.problem.status === 403 || e.problem.status === 404)) {
        void invalidate(clubId);
      }
    },
  });
}

export function useApprove(clubId: string) {
  return useClubWrite(clubId, (userId: string) =>
    unwrap(api.POST('/clubs/{clubId}/applications/{userId}/approve', { params: { path: { clubId, userId } } })),
  );
}

export function useReject(clubId: string) {
  return useClubWrite(clubId, ({ userId, reason }: { userId: string; reason?: string }) =>
    unwrap(
      api.POST('/clubs/{clubId}/applications/{userId}/reject', {
        params: { path: { clubId, userId } },
        // 이 앱은 '신청자에게 전달돼요'라고 알리고 받는다. 이 표시가 없으면 서버가 동아리 기록에만 남긴다
        body: { reason: reason || undefined, shareReason: true },
      }),
    ),
  );
}

/** 비우면 지운다. 본인이거나 부원 관리 권한자 */
export function useSetCohort(clubId: string) {
  return useClubWrite(clubId, ({ userId, cohort }: { userId: string; cohort?: number }) =>
    unwrap<unknown>(api.PUT('/clubs/{clubId}/members/{userId}/cohort', { params: { path: { clubId, userId } }, body: { cohort } })),
  );
}

export function useAssignRoles(clubId: string) {
  return useClubWrite(clubId, (body: { roleId: string; userIds: string[] }) =>
    unwrap(api.PUT('/clubs/{clubId}/members/roles', { params: { path: { clubId } }, body })),
  );
}

export function useKick(clubId: string) {
  return useClubWrite(clubId, (userId: string) =>
    unwrap(api.DELETE('/clubs/{clubId}/members/{userId}', { params: { path: { clubId, userId } } })),
  );
}

/** permissionsVersion: 나뉜 권한을 아는 앱이라는 표시. 빠지면 서버가 물품 · 게시글 권한을 공간 · 공지 권한에 맞춘다 */
export function useSaveRole(clubId: string) {
  return useClubWrite(clubId, ({ roleId, ...role }: { roleId?: string } & Omit<RoleRequest, 'permissionsVersion'>) => {
    const body: Required<RoleRequest> = { ...role, permissionsVersion: 2 };
    return roleId
      ? unwrap(api.PUT('/clubs/{clubId}/roles/{roleId}', { params: { path: { clubId, roleId } }, body }))
      : unwrap(api.POST('/clubs/{clubId}/roles', { params: { path: { clubId } }, body }));
  });
}

/** 매니저로 정하거나, 이미 매니저면 이름과 권한을 고친다. permissionsVersion은 역할 저장과 같다 */
export function useSetManager(clubId: string) {
  return useClubWrite(clubId, ({ userId, ...manager }: { userId: string } & Omit<ManagerRequest, 'permissionsVersion'>) => {
    const body: Required<ManagerRequest> = { ...manager, permissionsVersion: 2 };
    return unwrap(api.PUT('/clubs/{clubId}/members/{userId}/manager', { params: { path: { clubId, userId } }, body }));
  });
}

export function useDeleteRole(clubId: string) {
  return useClubWrite(clubId, (roleId: string) =>
    unwrap(api.DELETE('/clubs/{clubId}/roles/{roleId}', { params: { path: { clubId, roleId } } })),
  );
}

export function useJoinSettings(clubId: string) {
  return useClubWrite(clubId, (body: JoinSettingsRequest) =>
    unwrap(api.PUT('/clubs/{clubId}/join-settings', { params: { path: { clubId } }, body })),
  );
}

/** 지금 동아리 정보를 저장할 모양으로. 통째로 저장하므로 바꾸지 않은 칸은 이것으로 채운다. 앞 서버는 정기 연습을 주지 않아 빠지고, 빠지면 서버가 그대로 둔다 */
export const profileOf = (c: ClubPreview): UpdateProfileRequest => ({
  intro: c.intro,
  recruiting: c.recruiting,
  genres: c.genres,
  region: c.region,
  coverPhotoId: c.coverPhoto?.photoId,
  practiceTimes: c.practiceTimes,
});

export function useUpdateClubProfile(clubId: string) {
  const client = useQueryClient();
  const invalidate = useInvalidateClub();
  return useMutation({
    mutationFn: (body: UpdateProfileRequest) =>
      unwrap(api.PUT('/clubs/{clubId}/profile', { params: { path: { clubId } }, body })),
    onSuccess: () => Promise.all([invalidate(clubId), client.invalidateQueries({ queryKey: ['clubs'] })]),
  });
}

/** 소유자만, 30일에 한 번 */
export function useRenameClub(clubId: string) {
  const client = useQueryClient();
  const invalidate = useInvalidateClub();
  return useMutation({
    mutationFn: (name: string) => unwrap(api.PUT('/clubs/{clubId}/name', { params: { path: { clubId } }, body: { name } })),
    onSuccess: () => Promise.all([invalidate(clubId), client.invalidateQueries({ queryKey: ['clubs'] })]),
  });
}

export function useTransferOwner(clubId: string) {
  return useClubWrite(clubId, (body: { userId: string; previousOwnerRoleId?: string }) =>
    unwrap(api.POST('/clubs/{clubId}/owner-transfer', { params: { path: { clubId } }, body })),
  );
}

/** 지운 뒤에는 그 동아리 질의를 버린다 (다시 읽으면 404) */
export function useDeleteClub(clubId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: () => unwrap(api.DELETE('/clubs/{clubId}', { params: { path: { clubId } } })),
    onSuccess: () => {
      client.removeQueries({ queryKey: keys.club(clubId) });
      return Promise.all([
        client.invalidateQueries({ queryKey: keys.myClubs }),
        client.invalidateQueries({ queryKey: ['clubs'] }),
      ]);
    },
  });
}
