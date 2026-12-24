import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import type { components } from '../api/schema';
import { unwrap } from '../club/api';
import { monthDay, seoulDate, timeLabel } from '../reservation/seoul';

export type ServiceNotice = components['schemas']['ServiceNotice'];

const keys = { all: ['notices'] as const, list: ['notices', 'list'] as const, one: (id: string) => ['notices', id] as const };

/** 서비스 공지 (최신순, 20개씩). 로그인하지 않아도 읽는다 */
export function useNotices() {
  return useInfiniteQuery({
    queryKey: keys.list,
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => unwrap(api.GET('/notices', { params: { query: { cursor: pageParam } } })),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
  });
}

export function useNotice(noticeId: string) {
  return useQuery({
    queryKey: keys.one(noticeId),
    queryFn: () => unwrap(api.GET('/notices/{noticeId}', { params: { path: { noticeId } } })),
  });
}

/** 서비스 관리자: 올리기 · 고치기(일반 공지만) · 내리기 */
export function useNoticeActions() {
  const client = useQueryClient();
  const onSuccess = () => {
    void client.invalidateQueries({ queryKey: keys.all });
    void client.invalidateQueries({ queryKey: ['me', 'notifications'] });
  };
  return {
    publish: useMutation({
      mutationFn: (body: components['schemas']['NewServiceNoticeRequest']) => unwrap(api.POST('/admin/notices', { body })),
      onSuccess,
    }),
    edit: useMutation({
      mutationFn: ({ noticeId, ...body }: { noticeId: string } & components['schemas']['ServiceNoticeEditRequest']) =>
        unwrap(api.PUT('/admin/notices/{noticeId}', { params: { path: { noticeId } }, body })),
      onSuccess,
    }),
    remove: useMutation({
      mutationFn: (noticeId: string) => unwrap<unknown>(api.DELETE('/admin/notices/{noticeId}', { params: { path: { noticeId } } })),
      onSuccess,
    }),
  };
}

/** 언제 알렸는지가 기록이라 '3일 전' 대신 날짜와 시각을 그대로: '2026년 12월 25일 14:30' */
export function publishedLabel(iso: string): string {
  const date = seoulDate(iso);
  return `${Number(date.slice(0, 4))}년 ${monthDay(date)} ${timeLabel(iso)}`;
}
