import { Redirect, router, useLocalSearchParams } from 'expo-router';
import { ActivityIndicator, FlatList } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { useMyPosts } from '../../../../board/api';
import { postSub } from '../../../../board/labels';
import { ListLoading } from '../../../../ui/blocks';
import { Badge, Empty, ErrorState, Header, Loading, Row, Screen, goBackOr } from '../../../../ui/kit';

/** 이 동아리에 쓴 내 글 */
export default function MyClubPosts() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const me = useMe();
  const mine = useMyPosts('WRITTEN', clubId, !!me.data);
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  return (
    <Screen>
      <Header title="내 글" onBack={() => goBackOr(`/clubs/${clubId}/activity`)} />
      {mine.isPending ? (
        <ListLoading what="글을" />
      ) : !mine.data ? (
        <ErrorState message={messageOf(mine.error)} onRetry={() => void mine.refetch()} />
      ) : (
        <FlatList
          data={mine.data.pages.flatMap((p) => p.items)}
          keyExtractor={(m) => m.post.postId}
          renderItem={({ item: { post } }) => (
            <Row title={post.title} sub={postSub(post)} right={post.kind === 'NOTICE' ? <Badge label="공지" /> : undefined} onPress={() => router.push(`/clubs/${clubId}/board/${post.postId}`)} />
          )}
          onEndReached={() => mine.hasNextPage && !mine.isFetchingNextPage && mine.fetchNextPage()}
          ListEmptyComponent={<Empty title="아직 쓴 글이 없어요">게시판에 쓴 글이 여기에 모여요.</Empty>}
          ListFooterComponent={mine.isFetchingNextPage ? <ActivityIndicator /> : undefined}
          refreshing={mine.isRefetching && !mine.isFetchingNextPage}
          onRefresh={() => void mine.refetch()}
        />
      )}
    </Screen>
  );
}
