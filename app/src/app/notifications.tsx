import { router, useLocalSearchParams } from 'expo-router';
import { useEffect, useRef, useState } from 'react';
import { ActivityIndicator, FlatList, Pressable, StyleSheet, View } from 'react-native';
import { messageOf } from '../api/errors';
import { loginThenReturn } from '../auth/returnTo';
import { useMe } from '../auth/session';
import { NoticeList } from '../notice/NoticeList';
import { useNotifications, useReadUpTo, type NotificationItem } from '../notification/api';
import { hrefOf } from '../notification/links';
import { ago } from '../reservation/seoul';
import { IconCircle, ListLoading } from '../ui/blocks';
import { Button, Empty, ErrorState, Header, Icon, Loading, Screen, Segmented, Text, notify, type IconName } from '../ui/kit';
import { color, size, space, type } from '../ui/tokens';

const TABS = [
  { value: 'notice', label: '전체 공지' },
  { value: 'mine', label: '내 알림' },
] as const;

/** S-11 알림함 (FN-6). 전체 공지는 로그인하지 않아도 보이고, 이용할 수 없는 회원(정지 · 탈퇴 대기)은 공지만 본다 */
export default function Notifications() {
  const { tab } = useLocalSearchParams<{ tab?: string }>();
  const me = useMe();
  const [picked, setPicked] = useState<'mine' | 'notice' | undefined>(tab === 'notice' ? 'notice' : undefined);

  if (me.isPending) {
    return <Loading />;
  }
  const onlyNotice = !!me.data && me.data.status !== 'ACTIVE';
  const shown = onlyNotice ? 'notice' : (picked ?? (me.data ? 'mine' : 'notice'));
  return (
    <Screen>
      <Header title={onlyNotice ? '서비스 공지' : '알림'} />
      {onlyNotice ? null : <Segmented options={TABS} value={shown} onChange={setPicked} />}
      {shown === 'notice' ? (
        <NoticeList />
      ) : me.data ? (
        <Mine />
      ) : (
        <Empty title="로그인이 필요해요" action={<Button label="로그인" onPress={() => loginThenReturn('/notifications')} />}>
          로그인하면 내 알림이 보여요.
        </Empty>
      )}
    </Screen>
  );
}

/** 내 알림. 열면 맨 위 알림까지 읽음 */
function Mine() {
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
    <>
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
          ListEmptyComponent={<Empty title="새 알림이 없어요" action={<Button label="알림 설정 보기" onPress={() => router.navigate('/my')} />}>승인 결과나 공지가 오면 알려드릴게요.</Empty>}
          ListFooterComponent={list.isFetchingNextPage ? <ActivityIndicator /> : undefined}
          refreshing={list.isRefetching}
          onRefresh={() => list.refetch()}
        />
      )}
    </>
  );
}

/** 종류별 아이콘 */
function iconOf(kind: NotificationItem['type']): IconName {
  if (kind.startsWith('CLUB_')) return 'club';
  if (kind.startsWith('EVENT_')) return kind.includes('COMMENT') ? 'comment' : 'ticket';
  if (kind.startsWith('NOTICE_') || kind === 'SERVICE_NOTICE') return 'megaphone';
  if (kind.startsWith('POST_') || kind.startsWith('COMMENT_')) return 'comment';
  if (kind === 'REPORT_RECEIVED' || kind === 'CONTENT_REMOVED') return 'alert';
  return kind === 'RESERVATION_STARTING' || kind === 'RESERVATION_ENDING' || kind === 'ITEM_OVERDUE' ? 'clock' : 'events';
}

const styles = StyleSheet.create({
  row: { flexDirection: 'row', alignItems: 'center', gap: space.lg, minHeight: 76, paddingVertical: space.md, borderBottomWidth: 1, borderBottomColor: color.line },
});
