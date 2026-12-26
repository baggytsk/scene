import { useInfiniteQuery, useMutation, useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query';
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

/** 모두 읽음: 보고 있던 맨 위 알림까지 */
export function useReadUpTo() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (upTo: string) => unwrap(api.POST('/me/notifications/read', { body: { upTo } })),
    onSuccess: () => client.invalidateQueries({ queryKey: notificationKeys.list }),
  });
}

/** 누르거나 푸시로 연 알림 하나만 읽음. 실패해도 여는 것은 막지 않는다 */
export async function readOne(client: QueryClient, id: string) {
  const { response } = await api.POST('/me/notifications/{notificationId}/read', { params: { path: { notificationId: id } } }).catch(() => ({ response: undefined }));
  if (response?.ok) {
    void client.invalidateQueries({ queryKey: notificationKeys.list });
  }
}

export type NotificationCategory = components['schemas']['NotificationChoice']['category'];

const SETTINGS_KEY = ['me', 'notification-settings'] as const;

/** 종류별로 켠 것. 이 주소가 없는 앞 버전 서버면 오류로 남고, 부르는 화면이 그 자리만 숨긴다 */
export function useNotificationSettings() {
  return useQuery({ queryKey: SETTINGS_KEY, retry: false, queryFn: () => unwrap(api.GET('/me/notification-settings')) });
}

export function useChooseNotification() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({ category, enabled }: { category: NotificationCategory; enabled: boolean }) =>
      unwrap(api.PUT('/me/notification-settings/{category}', { params: { path: { category } }, body: { enabled } })),
    onSuccess: (settings) => client.setQueryData(SETTINGS_KEY, settings),
  });
}

/** 알림 받기 (앱만). 모두 끄는 스위치 */
export function usePushSetting() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (pushEnabled: boolean) => unwrap(api.PUT('/me/settings', { body: { pushEnabled } })),
    onSuccess: (me) => client.setQueryData(ME_KEY, me),
  });
}
