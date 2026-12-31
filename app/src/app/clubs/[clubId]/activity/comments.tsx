import { Redirect, router, useLocalSearchParams } from 'expo-router';
import { ActivityIndicator, FlatList } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { isWeb } from '../../../../auth/tokens';
import { useMyComments } from '../../../../board/api';
import { ago } from '../../../../reservation/seoul';
import { ActivityChips } from '../../../../board/ActivityChips';
import { Finished, ListLoading } from '../../../../ui/blocks';
import { Button, ErrorState, Header, Loading, Row, Screen, goBackOr } from '../../../../ui/kit';

/** 이 동아리에 단 내 댓글. 누르면 그 글로 */
export default function MyClubComments() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const me = useMe();
  const mine = useMyComments(clubId, !!me.data);
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  return (
    <Screen>
      <Header title={isWeb ? '내 활동' : '내 글'} onBack={() => goBackOr(`/clubs/${clubId}/activity`)} />
      <ActivityChips clubId={clubId} on="comments" />
      {mine.isPending ? (
        <ListLoading what="댓글을" />
      ) : !mine.data ? (
        <ErrorState message={messageOf(mine.error)} onRetry={() => void mine.refetch()} />
      ) : (
        <FlatList
          data={mine.data.pages.flatMap((p) => p.items)}
          keyExtractor={(c) => c.commentId}
          renderItem={({ item: c }) => <Row lines={2} title={c.body} sub={`${c.postTitle}, ${ago(c.createdAt)}`} onPress={() => router.push(`/clubs/${clubId}/board/${c.postId}`)} />}
          onEndReached={isWeb ? undefined : () => mine.hasNextPage && !mine.isFetchingNextPage && mine.fetchNextPage()}
          ListEmptyComponent={<Finished icon="comment" title="아직 단 댓글이 없어요">게시판에 단 댓글이 여기에 모여요.</Finished>}
          ListFooterComponent={
            isWeb ? (
              mine.hasNextPage ? (
                <Button variant="secondary" label="더보기" busy={mine.isFetchingNextPage} onPress={() => void mine.fetchNextPage()} />
              ) : undefined
            ) : mine.isFetchingNextPage ? (
              <ActivityIndicator />
            ) : undefined
          }
          refreshing={mine.isRefetching && !mine.isFetchingNextPage}
          onRefresh={() => void mine.refetch()}
        />
      )}
    </Screen>
  );
}
