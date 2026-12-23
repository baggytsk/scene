import { router } from 'expo-router';
import { useEffect, useRef } from 'react';
import { ActivityIndicator, FlatList } from 'react-native';
import { messageOf } from '../api/errors';
import { useMe } from '../auth/session';
import { useNotifications, useReadUpTo, type NotificationItem } from '../notification/api';
import { hrefOf } from '../notification/links';
import { ago } from '../reservation/seoul';
import { Button, Empty, ErrorState, Header, Loading, Row, RowNote, Screen, notify } from '../ui/kit';

/** 알림함 '내 알림' (FN-6). 열면 맨 위 알림까지 읽음 */
export default function Notifications() {
  const me = useMe();
  const list = useNotifications();
  const read = useReadUpTo();
  const readTop = useRef<string | null>(null);

  const items = list.data?.pages.flatMap((page) => page.items ?? []) ?? [];
  const top = items[0];
  const unread = list.data?.pages[0]?.unreadCount ?? 0;

  useEffect(() => {
    if (top && unread > 0 && readTop.current !== top.id) {
      readTop.current = top.id;
      read.mutate(top.id);
    }
  }, [top, unread, read]);

  if (me.isPending) {
    return <Loading />;
  }
  if (!me.data) {
    return (
      <Screen>
        <Header title="알림" />
        <Empty title="로그인이 필요해요" action={<Button label="로그인" onPress={() => router.push('/login')} />}>
          로그인하면 내 알림이 보여요.
        </Empty>
      </Screen>
    );
  }

  const open = (item: NotificationItem) => {
    if (!item.target) {
      notify('삭제된 내용입니다');
      return;
    }
    router.push(hrefOf(item.target));
  };

  const renderItem = ({ item }: { item: NotificationItem }) => (
    <Row
      title={item.body}
      lines={3}
      sub={`${item.club?.name ?? item.title}, ${ago(item.createdAt)}`}
      right={item.read ? null : <RowNote>새 알림</RowNote>}
      onPress={() => open(item)}
    />
  );

  return (
    <Screen>
      <Header title="알림" />
      {list.isPending ? (
        <Loading />
      ) : list.isError ? (
        <ErrorState message={messageOf(list.error)} onRetry={() => void list.refetch()} />
      ) : (
        <FlatList
          data={items}
          keyExtractor={(item) => item.id}
          renderItem={renderItem}
          onEndReached={() => list.hasNextPage && !list.isFetchingNextPage && list.fetchNextPage()}
          ListEmptyComponent={<Empty title="새 알림이 없어요">승인 결과나 공지가 오면 알려드릴게요.</Empty>}
          ListFooterComponent={list.isFetchingNextPage ? <ActivityIndicator /> : undefined}
          refreshing={list.isRefetching}
          onRefresh={() => list.refetch()}
        />
      )}
    </Screen>
  );
}
