import { router } from 'expo-router';
import { useEffect, useRef } from 'react';
import { ActivityIndicator, FlatList, Pressable, StyleSheet, View } from 'react-native';
import { messageOf } from '../api/errors';
import { useMe } from '../auth/session';
import { useNotifications, useReadUpTo, type NotificationItem } from '../notification/api';
import { hrefOf } from '../notification/links';
import { ago } from '../reservation/seoul';
import { IconCircle, ListLoading } from '../ui/blocks';
import { Button, Empty, ErrorState, Header, Icon, Loading, Screen, Text, notify, type IconName } from '../ui/kit';
import { color, size, space, type } from '../ui/tokens';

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
    if (!item.target || item.target.kind === 'NOTIFICATIONS') {
      notify('삭제된 내용입니다');
      return;
    }
    router.push(hrefOf(item.target));
  };

  const renderItem = ({ item }: { item: NotificationItem }) => (
    <Pressable accessibilityRole="button" onPress={() => open(item)} style={({ pressed }) => [styles.row, pressed && { opacity: 0.7 }]}>
      <IconCircle icon={iconOf(item.type)} on={!item.read} />
      <View style={{ flex: 1, gap: 4 }}>
        <Text style={type.bodyStrong} numberOfLines={3}>
          {item.body}
        </Text>
        <Text style={[type.rowSub, { color: color.sub }]} numberOfLines={1}>
          {[item.read ? undefined : '새 알림', item.club?.name ?? item.title, ago(item.createdAt)].filter(Boolean).join(', ')}
        </Text>
      </View>
      <Icon name="next" size={size.iconSm} color={color.faint} />
    </Pressable>
  );

  return (
    <Screen>
      <Header title="알림" />
      {list.isPending ? (
        <ListLoading what="알림을" left="round" />
      ) : list.isError ? (
        <ErrorState message={messageOf(list.error)} onRetry={() => void list.refetch()} />
      ) : (
        <FlatList
          data={items}
          keyExtractor={(item) => item.id}
          renderItem={renderItem}
          onEndReached={() => list.hasNextPage && !list.isFetchingNextPage && list.fetchNextPage()}
          ListEmptyComponent={<Empty title="새 알림이 없어요" action={<Button variant="secondary" label="알림 설정 보기" onPress={() => router.navigate('/my')} />}>승인 결과나 공지가 오면 알려드릴게요.</Empty>}
          ListFooterComponent={list.isFetchingNextPage ? <ActivityIndicator /> : undefined}
          refreshing={list.isRefetching}
          onRefresh={() => list.refetch()}
        />
      )}
    </Screen>
  );
}

/** 종류별 아이콘 */
function iconOf(kind: NotificationItem['type']): IconName {
  if (kind.startsWith('CLUB_')) return 'club';
  if (kind.startsWith('EVENT_')) return kind.includes('COMMENT') ? 'comment' : 'ticket';
  if (kind.startsWith('NOTICE_')) return 'megaphone';
  if (kind.startsWith('POST_') || kind.startsWith('COMMENT_')) return 'comment';
  if (kind === 'REPORT_RECEIVED' || kind === 'CONTENT_REMOVED') return 'alert';
  return kind === 'RESERVATION_STARTING' || kind === 'RESERVATION_ENDING' ? 'clock' : 'events';
}

const styles = StyleSheet.create({
  row: { flexDirection: 'row', alignItems: 'center', gap: space.lg, minHeight: 76, paddingVertical: space.md, borderBottomWidth: 1, borderBottomColor: color.line },
});
