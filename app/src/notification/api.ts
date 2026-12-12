import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import { apiError } from '../api/errors';
import type { components } from '../api/schema';
import { ME_KEY, useMe } from '../auth/session';

export type NotificationItem = components['schemas']['NotificationItem'];
export type NotificationLink = components['schemas']['NotificationLink'];

export const notificationKeys = {
  list: ['me', 'notifications'] as const,
  unread: ['me', 'notifications', 'unread'] as const,
};

async function unwrap<T>(call: Promise<{ data?: T; error?: unknown; response: Response }>): Promise<T> {
  const { data, error, response } = await call;
  if (!response.ok) {
    throw apiError(error, response);
  }
  return data as T;
}

/** 알림함 (최근 90일, 20개씩) */
export function useNotifications() {
  return useInfiniteQuery({
    queryKey: notificationKeys.list,
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => unwrap(api.GET('/me/notifications', { params: { query: { cursor: pageParam } } })),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
  });
}

/** 안 읽은 알림 수 (홈 종 표시). 로그인했을 때만 읽는다 */
export function useUnreadCount() {
  const me = useMe();
  return useQuery({
    queryKey: notificationKeys.unread,
    enabled: !!me.data && me.data.status === 'ACTIVE',
    queryFn: async () => (await unwrap(api.GET('/me/notifications'))).unreadCount,
    staleTime: 30_000,
  });
}

/** 알림함을 열 때 맨 위 알림까지 읽음 */
export function useReadUpTo() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (upTo: string) => unwrap(api.POST('/me/notifications/read', { body: { upTo } })),
    onSuccess: () => client.setQueryData(notificationKeys.unread, 0),
  });
}

/** 알림 설정 (앱만) */
export function usePushSetting() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (pushEnabled: boolean) => unwrap(api.PUT('/me/settings', { body: { pushEnabled } })),
    onSuccess: (me) => client.setQueryData(ME_KEY, me),
  });
}
