import { keepPreviousData, useInfiniteQuery, useMutation, useQueries, useQuery, useQueryClient } from '@tanstack/react-query';
import { useMemo } from 'react';
import { api } from '../api/client';
import type { components } from '../api/schema';
import { unwrap } from '../club/api';
import { AREAS, type Area, type Genre } from '../club/codes';
import { addDays, todaySeoul } from '../reservation/seoul';
import type { EventKind } from './codes';

export type EventCard = components['schemas']['EventCard'];
export type EventDetail = components['schemas']['EventDetail'];
export type EventBody = components['schemas']['EventBody'];
export type EventFields = components['schemas']['EventFields'];
export type ManagedEvent = components['schemas']['ManagedEvent'];
export type ReviewItem = components['schemas']['ReviewItem'];
export type ApplicationForm = components['schemas']['ApplicationFormView'];
export type FormRequest = components['schemas']['FormRequest'];
export type Ticket = components['schemas']['ApplicationTicket'];
export type Question = components['schemas']['Question'];
export type BankAccount = components['schemas']['BankAccount'];
export type ApplyRequest = components['schemas']['EventApplyRequest'];
export type Applicant = components['schemas']['EventApplicant'];
export type MyApplication = components['schemas']['MyApplication'];
export type EventCards = components['schemas']['EventSearch'];
export type When = 'UPCOMING' | 'PAST';
export type EventFilter = { kinds: EventKind[]; genres: Genre[]; areas: Area[] };

/** 질의 키. 행사 쓰기는 ['events'] 전체를 다시 읽는다 (목록 창 · 상세 · 내가 연 행사 · 검수가 서로 물려 있고 작다) */
export const eventKeys = {
  all: ['events'] as const,
  window: (from: string, days: number, filter: EventFilter) => ['events', 'window', from, days, filter] as const,
  list: (from: string, filter: EventFilter) => ['events', 'list', from, filter] as const,
  past: (filter: EventFilter) => ['events', 'past', filter] as const,
  search: (q: string) => ['events', 'search', q] as const,
  detail: (eventId: string) => ['events', 'detail', eventId] as const,
  comments: (eventId: string) => ['events', 'comments', eventId] as const,
  hosted: (when: When) => ['events', 'hosted', when] as const,
  managed: ['events', 'managed'] as const,
  club: (clubId: string, when: When) => ['events', 'club', clubId, when] as const,
  form: (eventId: string) => ['events', 'form', eventId] as const,
  roster: (eventId: string) => ['events', 'roster', eventId] as const,
  scraps: (when: When) => ['events', 'scraps', when] as const,
  marked: (when: When) => ['events', 'marked', when] as const,
  mine: (scope: When) => ['events', 'mine', scope] as const,
  reviews: (status: 'PENDING' | 'DONE') => ['events', 'reviews', status] as const,
};

/** [from, from + days) 서울 날짜. 서버 상한 42일. */
function fetchWindow(from: string, days: number, filter: EventFilter) {
  return unwrap(
    api.GET('/events', {
      params: { query: { from, to: addDays(from, days), kinds: filter.kinds, genre: filter.genres, region: filter.areas.flatMap((a) => AREAS[a].regions) } },
    }),
  );
}

export function useEventWindow(from: string, days: number, filter: EventFilter, enabled = true) {
  return useQuery({
    queryKey: eventKeys.window(from, days, filter),
    queryFn: () => fetchWindow(from, days, filter),
    placeholderData: keepPreviousData,
    enabled,
  });
}

/** 목록: 31일 창을 이어 부른다. 다음 창은 서버가 준 nextDate부터 */
const LIST_DAYS = 31;

export function useEventList(from: string, filter: EventFilter, enabled: boolean) {
  return useInfiniteQuery({
    queryKey: eventKeys.list(from, filter),
    initialPageParam: from,
    queryFn: ({ pageParam }) => fetchWindow(pageParam, LIST_DAYS, filter),
    // 앞으로 나아가지 않는 날짜가 오면 멈춘다 (하루 300개로 잘린 창)
    getNextPageParam: (last, _pages, at) => (last.nextDate && last.nextDate > at ? last.nextDate : undefined),
    placeholderData: keepPreviousData,
    enabled,
  });
}

/** 아직 안 끝난 행사에서 제목 · 장소 · 주최나 장르 · 형태 · 지역 이름으로 찾기 */
export function useEventSearch(q: string) {
  return useQuery({
    queryKey: eventKeys.search(q),
    queryFn: () => unwrap(api.GET('/events/search', { params: { query: { q } } })),
    placeholderData: keepPreviousData,
    enabled: q !== '',
  });
}

/** 끝난 행사, 최근에 끝난 순 */
export function usePastEvents(filter: EventFilter) {
  return useQuery({
    queryKey: eventKeys.past(filter),
    queryFn: () => unwrap(api.GET('/events/past', { params: { query: { kinds: filter.kinds, genre: filter.genres, region: filter.areas.flatMap((a) => AREAS[a].regions) } } })),
    placeholderData: keepPreviousData,
  });
}

export function useEvent(eventId: string) {
  return useQuery({
    queryKey: eventKeys.detail(eventId),
    queryFn: () => unwrap(api.GET('/events/{eventId}', { params: { path: { eventId } } })),
  });
}

export function useInvalidateEvents() {
  const client = useQueryClient();
  return () => client.invalidateQueries({ queryKey: eventKeys.all });
}

export function useCreateEvent() {
  const invalidate = useInvalidateEvents();
  return useMutation({
    mutationFn: (body: { hostClubId?: string; event: EventBody }) => unwrap(api.POST('/events', { body })),
    onSuccess: invalidate,
  });
}

export function useUpdateEvent(eventId: string) {
  const invalidate = useInvalidateEvents();
  return useMutation({
    mutationFn: (body: { version: number; event: EventBody }) =>
      unwrap(api.PUT('/events/{eventId}', { params: { path: { eventId } }, body })),
    onSuccess: invalidate,
  });
}

export function useCancelEvent(eventId: string) {
  const invalidate = useInvalidateEvents();
  return useMutation({
    mutationFn: () => unwrap(api.POST('/events/{eventId}/cancel', { params: { path: { eventId } } })),
    onSettled: invalidate,
  });
}

/** 지운 행사의 상세는 다시 읽지 않고 버린다 (404가 화면에 스치지 않게) */
export function useDeleteEvent(eventId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: () => unwrap(api.DELETE('/events/{eventId}', { params: { path: { eventId } } })),
    onSuccess: () =>
      client.invalidateQueries({ queryKey: eventKeys.all, predicate: (q) => !['detail', 'comments', 'form', 'roster'].includes(q.queryKey[1] as string) }),
  });
}

/** 좋아요: 먼저 바꾸고 실패하면 되돌린다 */
export function useLikeEvent(eventId: string) {
  const client = useQueryClient();
  const key = eventKeys.detail(eventId);
  return useMutation({
    mutationFn: (on: boolean) => {
      const params = { params: { path: { eventId } } };
      return unwrap<unknown>(on ? api.PUT('/events/{eventId}/like', params) : api.DELETE('/events/{eventId}/like', params));
    },
    onMutate: async (on) => {
      await client.cancelQueries({ queryKey: key });
      const before = client.getQueryData<EventDetail>(key);
      if (before && before.likedByMe !== on) {
        client.setQueryData<EventDetail>(key, { ...before, likedByMe: on, likeCount: before.likeCount + (on ? 1 : -1) });
      }
      return before;
    },
    onError: (_error, _on, before) => before && client.setQueryData(key, before),
    onSettled: () => client.invalidateQueries({ queryKey: key }),
  });
}

// ── 스크랩 (나만 보는 모음) ──

export function useScraps(when: When, enabled = true) {
  return useQuery({
    queryKey: eventKeys.scraps(when),
    queryFn: () => unwrap(api.GET('/me/scraps', { params: { query: { when } } })),
    enabled,
  });
}

/** 스크랩한 다가오는 행사의 번호 (목록의 표시) */
export function useScrapped(enabled: boolean): Set<string> {
  const items = useScraps('UPCOMING', enabled).data?.items;
  return useMemo(() => new Set(enabled ? items?.map((e) => e.eventId) : []), [enabled, items]);
}

/** 먼저 바꾸고 실패하면 되돌린다. card는 목록에서 누를 때 */
export function useScrapEvent() {
  const client = useQueryClient();
  const list = eventKeys.scraps('UPCOMING');
  return useMutation({
    mutationFn: ({ eventId, on }: { eventId: string; on: boolean; card?: EventCard }) => {
      const params = { params: { path: { eventId } } };
      return unwrap<unknown>(on ? api.PUT('/events/{eventId}/scrap', params) : api.DELETE('/events/{eventId}/scrap', params));
    },
    onMutate: async ({ eventId, on, card }) => {
      const detail = eventKeys.detail(eventId);
      await Promise.all([client.cancelQueries({ queryKey: list }), client.cancelQueries({ queryKey: detail })]);
      const change = (to: boolean) => {
        client.setQueryData<EventDetail>(detail, (e) => e && { ...e, scrappedByMe: to });
        client.setQueryData<EventCards>(list, (old) => {
          if (!old) return old;
          const rest = old.items.filter((e) => e.eventId !== eventId);
          return { ...old, items: to && card ? [...rest, card] : to ? old.items : rest };
        });
      };
      change(on);
      return () => change(!on);
    },
    onError: (_error, _input, undo) => undo?.(),
    onSettled: (_data, _error, { eventId }) =>
      Promise.all([client.invalidateQueries({ queryKey: ['events', 'scraps'] }), client.invalidateQueries({ queryKey: eventKeys.detail(eventId) })]),
  });
}

export function useHostedEvents(when: When, enabled = true) {
  return useQuery({
    queryKey: eventKeys.hosted(when),
    queryFn: () => unwrap(api.GET('/me/events/hosted', { params: { query: { when } } })),
    enabled,
  });
}

export function useClubEvents(clubId: string, when: When, enabled: boolean) {
  return useQuery({
    queryKey: eventKeys.club(clubId, when),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/events', { params: { path: { clubId }, query: { when } } })),
    enabled,
  });
}

/** 이 동아리가 여는 다가오는 공개 행사 (앞으로 42일). 누구나 볼 수 있는 행사 목록에서 고른다 */
export function useEventsOfClub(clubId: string) {
  const list = useEventWindow(todaySeoul(), MAX_DAYS, ANY);
  return { items: (list.data?.items ?? []).filter((e) => e.host.club?.clubId === clubId) };
}

const MAX_DAYS = 42;
const ANY: EventFilter = { kinds: [], genres: [], areas: [] };

/** 동아리 여러 곳의 행사를 한꺼번에 (내가 연 행사의 '동아리 명의') */
export function useEventsOfClubs(clubIds: string[], when: When) {
  return useQueries({
    queries: clubIds.map((clubId) => ({
      queryKey: eventKeys.club(clubId, when),
      queryFn: () => unwrap(api.GET('/clubs/{clubId}/events', { params: { path: { clubId }, query: { when } } })),
    })),
  });
}

// ── 신청 양식 · 신청 · 명단 ──

/** 종류 · 질문 · 받을 정보 · 계좌 (로그인 회원) */
export function useApplicationForm(eventId: string, enabled = true) {
  return useQuery({
    queryKey: eventKeys.form(eventId),
    queryFn: () => unwrap(api.GET('/events/{eventId}/application-form', { params: { path: { eventId } } })),
    enabled,
  });
}

/** version은 양식의 manage.version (행사 수정과 같은 판) */
export function useSaveForm(eventId: string) {
  const invalidate = useInvalidateEvents();
  return useMutation({
    mutationFn: (body: FormRequest) => unwrap(api.PUT('/events/{eventId}/application-form', { params: { path: { eventId } }, body })),
    onSuccess: invalidate,
  });
}

/** 실패해도 다시 읽는다: 자리 · 마감이 그사이 바뀐 것이다 */
export function useApplyEvent(eventId: string) {
  const invalidate = useInvalidateEvents();
  return useMutation({
    mutationFn: (body: ApplyRequest) => unwrap(api.POST('/events/{eventId}/applications', { params: { path: { eventId } }, body })),
    // 기다리지 않는다: 새로 읽는 동안 완료 화면이 늦지 않게
    onSettled: () => void invalidate(),
  });
}

export function useCancelApplication(eventId: string) {
  const invalidate = useInvalidateEvents();
  return useMutation({
    mutationFn: () => unwrap<unknown>(api.DELETE('/events/{eventId}/applications/me', { params: { path: { eventId } } })),
    onSettled: invalidate,
  });
}

/** 내가 신청한 행사: 행사마다 마지막 신청 하나 (취소 포함) */
export function useMyApplications(scope: When, enabled = true) {
  return useInfiniteQuery({
    queryKey: eventKeys.mine(scope),
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => unwrap(api.GET('/me/applications', { params: { query: { scope, cursor: pageParam } } })),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
    enabled,
  });
}

/** 앱에서 신청한 행사에는 지역 · 출처가 없다 */
export type AppliedEvent = EventCard | MyApplication['event'];

/** '신청했어요'로 보이는 행사: 앱에서 신청 중인 것(첫 30개)과 앱 밖에서 신청했다고 직접 표시한 것, 시작순 */
export function useAppliedEvents(enabled: boolean, when: When = 'UPCOMING'): AppliedEvent[] {
  const mine = useMyApplications(when, enabled).data?.pages[0]?.items;
  const marked = useMarkedEvents(when, enabled).data?.items;
  return useMemo(() => {
    if (!enabled) return [];
    const inApp = (mine ?? []).filter((a) => a.status === 'APPLIED').map((a) => a.event);
    return [...inApp, ...(marked ?? [])].sort((a, b) => Date.parse(a.startsAt) - Date.parse(b.startsAt));
  }, [enabled, mine, marked]);
}

/** 신청한 행사를 다 아는지. 하나라도 모르면 '없다'고 말하지 않는다. failed는 읽어 둔 것도 없을 때만 */
export function useAppliedStatus(enabled: boolean, when: When = 'UPCOMING') {
  const both = [useMyApplications(when, enabled), useMarkedEvents(when, enabled)];
  return {
    loading: enabled && both.some((q) => q.isPending),
    failed: both.some((q) => q.isError && !q.data),
    retry: () => both.forEach((q) => void q.refetch()),
  };
}

// ── 내가 신청했어요 (앱 밖에서 신청하는 행사, 나만 본다) ──

export function useMarkedEvents(when: When, enabled = true) {
  return useQuery({
    queryKey: eventKeys.marked(when),
    queryFn: () => unwrap(api.GET('/me/applied-marks', { params: { query: { when } } })),
    enabled,
  });
}

/** 먼저 바꾸고 실패하면 되돌린다 */
export function useMarkApplied(eventId: string) {
  const client = useQueryClient();
  const detail = eventKeys.detail(eventId);
  const change = (on: boolean) => client.setQueryData<EventDetail>(detail, (e) => e && { ...e, appliedMark: on });
  return useMutation({
    mutationFn: (on: boolean) => {
      const params = { params: { path: { eventId } } };
      return unwrap<unknown>(on ? api.PUT('/events/{eventId}/applied-mark', params) : api.DELETE('/events/{eventId}/applied-mark', params));
    },
    onMutate: async (on) => {
      await client.cancelQueries({ queryKey: detail });
      change(on);
    },
    onError: (_error, on) => change(!on),
    onSettled: () => Promise.all([client.invalidateQueries({ queryKey: ['events', 'marked'] }), client.invalidateQueries({ queryKey: detail })]),
  });
}

/** 실명 · 연락처가 들어 있어 화면을 나가면 캐시에서 지운다 */
export function useRoster(eventId: string, enabled: boolean) {
  return useQuery({
    queryKey: eventKeys.roster(eventId),
    queryFn: () => unwrap(api.GET('/events/{eventId}/applications', { params: { path: { eventId } } })),
    enabled,
    gcTime: 0,
  });
}

// ── 댓글 ──

export function useEventComments(eventId: string, enabled = true) {
  return useQuery({
    queryKey: eventKeys.comments(eventId),
    queryFn: () => unwrap(api.GET('/events/{eventId}/comments', { params: { path: { eventId } } })),
    enabled,
  });
}

export function useEventCommentActions(eventId: string) {
  const client = useQueryClient();
  // 상세의 댓글 수도 같이
  const settled = () =>
    Promise.all([
      client.invalidateQueries({ queryKey: eventKeys.comments(eventId) }),
      client.invalidateQueries({ queryKey: eventKeys.detail(eventId) }),
    ]);
  const create = useMutation({
    mutationFn: (body: { body: string; parentId?: string }) =>
      unwrap(api.POST('/events/{eventId}/comments', { params: { path: { eventId } }, body })),
    onSuccess: settled,
  });
  const remove = useMutation({
    mutationFn: (commentId: string) =>
      unwrap(api.DELETE('/events/{eventId}/comments/{commentId}', { params: { path: { eventId, commentId } } })),
    onSettled: settled,
  });
  const like = useMutation({
    mutationFn: ({ commentId, on }: { commentId: string; on: boolean }) => {
      const params = { params: { path: { eventId, commentId } } };
      return unwrap<unknown>(
        on ? api.PUT('/events/{eventId}/comments/{commentId}/like', params) : api.DELETE('/events/{eventId}/comments/{commentId}/like', params),
      );
    },
    onSettled: () => client.invalidateQueries({ queryKey: eventKeys.comments(eventId) }),
  });
  return { create, remove, like };
}

// ── 검수 (서비스 관리자) ──

export function useReviews(status: 'PENDING' | 'DONE', enabled: boolean) {
  return useInfiniteQuery({
    queryKey: eventKeys.reviews(status),
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => unwrap(api.GET('/admin/reviews', { params: { query: { status, cursor: pageParam } } })),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
    enabled,
  });
}

/** version은 화면에 보이던 검수 판. 그사이 바뀌었으면 409 REVIEW_STALE */
export function useDecideReview() {
  const invalidate = useInvalidateEvents();
  return useMutation({
    mutationFn: ({ reviewId, version, reason }: { reviewId: string; version: number; reason?: string }) => {
      const path = { reviewId };
      return unwrap<unknown>(
        reason === undefined
          ? api.POST('/admin/reviews/{reviewId}/approve', { params: { path }, body: { version } })
          : api.POST('/admin/reviews/{reviewId}/reject', { params: { path }, body: { version, reason } }),
      );
    },
    onSettled: invalidate,
  });
}
