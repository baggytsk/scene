import { useQueryClient } from '@tanstack/react-query';
import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ActivityIndicator, FlatList, Pressable, StyleSheet, View } from 'react-native';
import { messageOf } from '../api/errors';
import { loginThenReturn } from '../auth/returnTo';
import { useMe } from '../auth/session';
import { isWeb } from '../auth/tokens';
import { NoticeList } from '../notice/NoticeList';
import { readOne, useNotifications, useReadUpTo, type NotificationItem } from '../notification/api';
import { hrefOf } from '../notification/links';
import { ago } from '../reservation/seoul';
import { ListLoading } from '../ui/blocks';
import { Button, Empty, ErrorState, Header, HeaderAction, Loading, Note, Screen, Segmented, Text, notify } from '../ui/kit';
import { color, radius, space, type } from '../ui/tokens';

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
      <Header title={onlyNotice ? '서비스 공지' : '알림'} right={!isWeb && shown === 'mine' && me.data ? <ReadAll /> : undefined} />
      {onlyNotice ? null : <Segmented ink options={TABS} value={shown} onChange={setPicked} />}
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

/** 보고 있는 맨 위 알림까지 읽음으로. 안 읽은 것이 있을 때만 보인다. 웹은 목록 맨 아래 버튼이다 */
function ReadAll({ bottom }: { bottom?: boolean }) {
  const first = useNotifications().data?.pages[0];
  const read = useReadUpTo();
  const top = first?.items[0];
  if (!top || !first.unreadCount) return null;
  const mark = () => read.mutate(top.id, { onError: (e) => notify('읽음으로 바꾸지 못했어요', messageOf(e)) });
  return bottom ? <Button variant="secondary" label="모두 읽음으로 표시" busy={read.isPending} onPress={mark} /> : <HeaderAction label="모두 읽음으로 표시" busy={read.isPending} onPress={mark} />;
}

/** 내 알림. 누른 것만 읽음이 된다 */
function Mine() {
  const list = useNotifications();
  const client = useQueryClient();
  const items = list.data?.pages.flatMap((page) => page.items ?? []) ?? [];

  const open = async (item: NotificationItem) => {
    // 웹은 누른 한 건만 읽음으로 바꾼 뒤 이동한다
    if (!item.read && isWeb) await readOne(client, item.id);
    else if (!item.read) void readOne(client, item.id);
    if (!item.target || item.target.kind === 'NOTIFICATIONS') {
      notify('삭제된 내용입니다');
      return;
    }
    router.push(hrefOf(item.target));
  };

  const renderItem = ({ item }: { item: NotificationItem }) => (
    <Pressable accessibilityRole="button" onPress={() => void open(item)} style={({ pressed }) => [styles.row, pressed && { opacity: 0.7 }]}>
      <View style={[styles.dot, !item.read && { backgroundColor: color.primary }]} />
      <View style={{ flex: 1, gap: 4 }}>
        <Text style={type.bodyStrong} numberOfLines={3}>
          {item.body}
        </Text>
        <Text style={[type.rowSub, { color: color.sub }]} numberOfLines={1}>
          {[item.read ? undefined : '새 알림', item.club?.name ?? item.title, ago(item.createdAt)].filter(Boolean).join(', ')}
        </Text>
      </View>
    </Pressable>
  );

  return (
    <>
      {list.isPending ? (
        <ListLoading what="알림을" />
      ) : list.isError ? (
        <ErrorState message={messageOf(list.error)} onRetry={() => void list.refetch()} />
      ) : (
        <FlatList
          data={items}
          keyExtractor={(item) => item.id}
          renderItem={renderItem}
          onEndReached={isWeb ? undefined : () => list.hasNextPage && !list.isFetchingNextPage && list.fetchNextPage()}
          ListEmptyComponent={<Empty icon="bell" title="새 알림이 없어요" action={<Button variant="secondary" label="프로필에서 알림 설정하기" onPress={() => router.push('/me/notifications')} />} />}
          ListFooterComponent={
            isWeb ? (
              <View style={{ gap: space.md, paddingVertical: space.lg }}>
                {list.hasNextPage ? <Button variant="secondary" label="더보기" busy={list.isFetchingNextPage} onPress={() => void list.fetchNextPage()} /> : null}
                {items.length && !list.hasNextPage ? <Note>알림은 90일 동안 보관해요. 누르면 해당 화면으로 이동해요.</Note> : null}
                <ReadAll bottom />
              </View>
            ) : list.isFetchingNextPage ? (
              <ActivityIndicator />
            ) : items.length && !list.hasNextPage ? (
              <View style={{ paddingVertical: space.lg }}>
                <Note>알림은 90일 동안 보관해요. 누르면 해당 화면으로 이동해요.</Note>
              </View>
            ) : undefined
          }
          refreshing={list.isRefetching}
          onRefresh={() => list.refetch()}
        />
      )}
    </>
  );
}

const styles = StyleSheet.create({
  row: { flexDirection: 'row', gap: space.md, paddingVertical: 14 },
  // 첫 줄 글의 가운데
  dot: { width: 8, height: 8, marginTop: 6, borderRadius: radius.pill },
});
