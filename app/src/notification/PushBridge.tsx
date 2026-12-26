import { useQueryClient } from '@tanstack/react-query';
import * as Notifications from 'expo-notifications';
import { router, usePathname } from 'expo-router';
import { useEffect } from 'react';
import { useMe } from '../auth/session';
import { keys as clubKeys } from '../club/api';
import { notificationKeys, readOne } from './api';
import { hrefOf, targetOfPush, type Target } from './links';
import { registerIfPermitted, setUpForeground } from './push';

setUpForeground();

/**
 * 앱(웹 아님)에서만 둔다. 로그인돼 있으면 이 기기를 등록하고, 푸시를 누르면(앱이 꺼져 있었어도) 그 화면으로 간다.
 * 앞에 떠 있을 때 온 푸시는 알림함 · 안 읽은 수를 다시 읽게 한다. 예약 알림이면 그 동아리와 내 일정도 다시 읽는다
 * (내 대기가 승인 · 거절된 경우).
 */
export function PushBridge() {
  const me = useMe();
  const client = useQueryClient();
  const active = me.data?.status === 'ACTIVE';
  // 누구인지 알기 전이면 비어 있다. 로그인하지 않았으면 GUEST
  const status = me.data?.status ?? (me.isSuccess ? 'GUEST' : undefined);
  const starting = usePathname() === '/';
  const last = Notifications.useLastNotificationResponse();

  useEffect(() => {
    if (active) {
      void registerIfPermitted();
    }
  }, [active]);

  const refresh = (target: Target | null) => {
    void client.invalidateQueries({ queryKey: notificationKeys.list });
    if (target?.clubId && (target.kind.startsWith('RESERVATION') || target.kind === 'RECURRENCE')) {
      void client.invalidateQueries({ queryKey: clubKeys.club(target.clubId) });
      void client.invalidateQueries({ queryKey: clubKeys.myReservations });
    }
    if (target?.kind === 'EVENT' || target?.kind === 'ADMIN_REVIEWS') {
      void client.invalidateQueries({ queryKey: ['events'] });
    }
  };

  useEffect(() => {
    // 누구인지 안 다음에, 시작 화면이 홈으로 옮긴 뒤에 연다
    if (!status || starting) {
      return;
    }
    if (status === 'WITHDRAWAL_PENDING' || status === 'SUSPENDED') {
      // 그 화면이 먼저다. 나중에 열리지 않게 버린다
      if (last) void Notifications.clearLastNotificationResponseAsync();
      return;
    }
    if (last && last.actionIdentifier === Notifications.DEFAULT_ACTION_IDENTIFIER) {
      const data = last.notification.request.content.data;
      const target = targetOfPush(data);
      if (status === 'ACTIVE' && typeof data?.notificationId === 'string') {
        void readOne(client, data.notificationId);
      }
      refresh(target);
      router.push(hrefOf(target));
      void Notifications.clearLastNotificationResponseAsync();
    }
  }, [last, client, status, starting]);

  useEffect(() => {
    const sub = Notifications.addNotificationReceivedListener((n) => {
      refresh(targetOfPush(n.request.content.data));
    });
    return () => sub.remove();
  }, [client]);

  return null;
}
