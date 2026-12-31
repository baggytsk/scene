import { useQueryClient } from '@tanstack/react-query';
import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { loginThenReturn } from '../auth/returnTo';
import { useMe } from '../auth/session';
import { NoticeList } from '../notice/NoticeList';
import { readOne, useNotifications, useReadUpTo, type NotificationItem } from '../notification/api';
import { hrefOf } from '../notification/links';
import { ago } from '../reservation/seoul';
import { toast } from '../web/dialog';
import { Page } from '../web/Page';
import { Empty, Failed, ListLoading } from '../web/parts';

const TABS = [
  { value: 'notice', label: '전체 공지' },
  { value: 'mine', label: '내 알림' },
] as const;

/** 웹 알림함. 전체 공지는 로그인하지 않아도 보이고, 이용할 수 없는 회원(정지 · 탈퇴 대기)은 공지만 본다 */
export default function Notifications() {
  const { tab } = useLocalSearchParams<{ tab?: string }>();
  const me = useMe();
  const [picked, setPicked] = useState<'mine' | 'notice' | undefined>(tab === 'notice' ? 'notice' : undefined);

  if (me.isPending) {
    return (
      <Page title="알림">
        <ListLoading what="알림을" />
      </Page>
    );
  }
  const onlyNotice = !!me.data && me.data.status !== 'ACTIVE';
  const shown = onlyNotice ? 'notice' : (picked ?? (me.data ? 'mine' : 'notice'));
  const pick = (value: 'mine' | 'notice') => {
    setPicked(value);
    router.setParams({ tab: value === 'notice' ? 'notice' : undefined });
  };
  return (
    <Page title={onlyNotice ? '서비스 공지' : '알림'}>
      <div className="narrow">
        <div className="page-head">
          <h1>{onlyNotice ? '서비스 공지' : '알림'}</h1>
        </div>
        {onlyNotice ? null : (
          <div className="segment" role="radiogroup" aria-label="알림 종류" style={{ marginBottom: 16 }}>
            {TABS.map((t) => (
              <button key={t.value} type="button" role="radio" aria-checked={shown === t.value} onClick={() => pick(t.value)}>
                {t.label}
              </button>
            ))}
          </div>
        )}
        {shown === 'notice' ? (
          <NoticeList />
        ) : me.data ? (
          <Mine />
        ) : (
          <Empty
            icon="bell"
            title="로그인이 필요해요"
            action={
              <button className="primary" type="button" onClick={() => loginThenReturn('/notifications')}>
                로그인
              </button>
            }
          >
            로그인하면 내 알림이 보여요.
          </Empty>
        )}
      </div>
    </Page>
  );
}

/** 보고 있는 맨 위 알림까지 읽음으로. 목록 맨 아래에만 둔다 */
function ReadAll() {
  const first = useNotifications().data?.pages[0];
  const read = useReadUpTo();
  const top = first?.items[0];
  if (!top || !first.unreadCount) return null;
  return (
    <button
      className="secondary"
      type="button"
      disabled={read.isPending}
      onClick={() => read.mutate(top.id, { onError: () => toast('읽음으로 바꾸지 못했어요') })}
    >
      모두 읽음으로 표시
    </button>
  );
}

/** 내 알림. 누른 한 건만 읽음이 된다 */
function Mine() {
  const list = useNotifications();
  const client = useQueryClient();
  const items = list.data?.pages.flatMap((page) => page.items ?? []) ?? [];

  const open = async (item: NotificationItem) => {
    if (!item.read) await readOne(client, item.id);
    if (!item.target || item.target.kind === 'NOTIFICATIONS') {
      toast('삭제된 내용입니다');
      return;
    }
    router.push(hrefOf(item.target));
  };

  if (list.isPending) return <ListLoading what="알림을" />;
  if (list.isError) return <Failed error={list.error} onRetry={() => void list.refetch()} />;
  if (!items.length) {
    return (
      <Empty
        icon="bell"
        title="새 알림이 없어요"
        action={
          <button className="secondary" type="button" onClick={() => router.push('/me/notifications')}>
            프로필에서 알림 설정하기
          </button>
        }
      />
    );
  }
  return (
    <>
      <div className="notif-list">
        {items.map((item) => (
          <button key={item.id} className={`notif-row${item.read ? '' : ' unread'}`} type="button" onClick={() => void open(item)}>
            <span className="notif-dot" aria-hidden />
            <span className="notif-main">
              <b>{item.body}</b>
              <span>{[item.read ? undefined : '새 알림', item.club?.name ?? item.title, ago(item.createdAt)].filter(Boolean).join(', ')}</span>
            </span>
          </button>
        ))}
      </div>
      <div className="list-foot">
        {list.hasNextPage ? (
          <button className="secondary" type="button" disabled={list.isFetchingNextPage} onClick={() => void list.fetchNextPage()}>
            더보기
          </button>
        ) : (
          <p className="note">알림은 90일 동안 보관해요. 누르면 해당 화면으로 이동해요.</p>
        )}
        <ReadAll />
      </div>
    </>
  );
}
