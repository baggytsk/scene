import { router } from 'expo-router';
import { useEffect, useRef } from 'react';
import { ActivityIndicator, FlatList, Pressable, View } from 'react-native';
import { messageOf } from '../api/errors';
import { useMe } from '../auth/session';
import { useNotifications, useReadUpTo, type NotificationItem } from '../notification/api';
import { hrefOf } from '../notification/links';
import { Button, Empty, ErrorText, Header, Loading, Screen, Sub, Text, notify, shortDate } from '../ui/kit';
import { color, type, space, radius } from '../ui/tokens';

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
        <Sub>로그인하면 내 알림이 보여요</Sub>
        <View style={{ flex: 1 }} />
        <Button label="로그인" onPress={() => router.push('/login')} />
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
    <Pressable onPress={() => open(item)} style={{ paddingVertical: 14, borderBottomWidth: 1, borderColor: color.line, gap: space.xs }}>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: 6 }}>
        {item.read ? null : <View style={{ width: 6, height: 6, borderRadius: radius.pill, backgroundColor: color.danger }} />}
        <Text style={[type.caption, { color: color.sub }]}>{item.title}</Text>
      </View>
      <Text>{item.body}</Text>
      <Text style={[type.caption, { color: color.sub }]}>{shortDate(item.createdAt, true)}</Text>
    </Pressable>
  );

  return (
    <Screen>
      <Header title="알림" />
      {list.isPending ? (
        <Loading />
      ) : list.isError ? (
        <ErrorText>{messageOf(list.error)}</ErrorText>
      ) : (
        <FlatList
          data={items}
          keyExtractor={(item) => item.id}
          renderItem={renderItem}
          onEndReached={() => list.hasNextPage && !list.isFetchingNextPage && list.fetchNextPage()}
          ListEmptyComponent={<Empty>최근 90일 동안 온 알림이 없어요</Empty>}
          ListFooterComponent={list.isFetchingNextPage ? <ActivityIndicator /> : undefined}
          refreshing={list.isRefetching}
          onRefresh={() => list.refetch()}
        />
      )}
    </Screen>
  );
}
