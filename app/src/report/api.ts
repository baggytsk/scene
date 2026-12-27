import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import type { components } from '../api/schema';
import { unwrap } from '../club/api';

export type ReportItem = components['schemas']['ReportItem'];
export type ReportDetail = components['schemas']['ReportDetail'];

const keys = {
  blocks: ['me', 'blocks'] as const,
  reports: ['reports'] as const,
};

export function useReport() {
  return useMutation({
    mutationFn: (body: components['schemas']['ReportRequest']) => unwrap<unknown>(api.POST('/reports', { body })),
  });
}

export function useBlocks(enabled = true) {
  return useQuery({ queryKey: keys.blocks, queryFn: () => unwrap(api.GET('/me/blocks')), enabled });
}

/** 차단 · 풀기. 글 · 댓글 · 댓글 수 · 부원 고르기가 모두 달라져 다 다시 읽는다 */
export function useSetBlock() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({ userId, on }: { userId: string; on: boolean }) => {
      const params = { params: { path: { userId } } };
      return unwrap<unknown>(on ? api.PUT('/me/blocks/{userId}', params) : api.DELETE('/me/blocks/{userId}', params));
    },
    onSuccess: () => {
      void client.invalidateQueries();
    },
  });
}

// ── 서비스 관리자 ──

export function useReports(status: 'PENDING' | 'DONE', enabled: boolean) {
  return useInfiniteQuery({
    queryKey: [...keys.reports, 'list', status],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => unwrap(api.GET('/admin/reports', { params: { query: { status, cursor: pageParam } } })),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
    enabled,
  });
}

export function useReportDetail(reportId: string, enabled: boolean) {
  return useQuery({
    queryKey: [...keys.reports, 'detail', reportId],
    queryFn: () => unwrap(api.GET('/admin/reports/{reportId}', { params: { path: { reportId } } })),
    enabled,
  });
}

/** 처리(내용 지우기 · 정지) 또는 반려. 다른 관리자가 먼저 했으면 409, 다시 읽으면 그 결과가 보인다 */
export function useHandleReport(reportId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (body: components['schemas']['ReportResolveRequest'] | 'DISMISS') => {
      const params = { path: { reportId } };
      return unwrap<unknown>(body === 'DISMISS' ? api.POST('/admin/reports/{reportId}/dismiss', { params }) : api.POST('/admin/reports/{reportId}/resolve', { params, body }));
    },
    onSettled: () => client.invalidateQueries({ queryKey: keys.reports }),
  });
}

export function useLiftSuspension() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (suspensionId: string) => unwrap<unknown>(api.DELETE('/admin/suspensions/{suspensionId}', { params: { path: { suspensionId } } })),
    onSettled: () => client.invalidateQueries({ queryKey: keys.reports }),
  });
}
