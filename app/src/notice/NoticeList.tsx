import { router } from 'expo-router';
import { ActivityIndicator, FlatList } from 'react-native';
import { messageOf } from '../api/errors';
import { ago } from '../reservation/seoul';
import { ListLoading } from '../ui/blocks';
import { Badge, Empty, ErrorState, Row } from '../ui/kit';
import { useNotices } from './api';

/** 알림함 '전체 공지' */
export function NoticeList() {
  const list = useNotices();
  if (list.isPending) return <ListLoading what="공지를" />;
  if (!list.data) return <ErrorState message={messageOf(list.error)} onRetry={() => void list.refetch()} />;
  return (
    <FlatList
      data={list.data.pages.flatMap((p) => p.items)}
      keyExtractor={(n) => n.noticeId}
      renderItem={({ item }) => (
        <Row title={item.title} lines={2} sub={ago(item.publishedAt)} right={item.important ? <Badge label="중요" /> : undefined} onPress={() => router.push(`/notices/${item.noticeId}`)} />
      )}
      onEndReached={() => list.hasNextPage && !list.isFetchingNextPage && list.fetchNextPage()}
      ListEmptyComponent={<Empty title="아직 공지가 없어요">서비스 점검이나 약관이 바뀌는 소식을 여기에 알려드려요.</Empty>}
      ListFooterComponent={list.isFetchingNextPage ? <ActivityIndicator /> : undefined}
      refreshing={list.isRefetching && !list.isFetchingNextPage}
      onRefresh={() => list.refetch()}
    />
  );
}
