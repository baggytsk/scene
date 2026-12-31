import { Redirect, useLocalSearchParams } from 'expo-router';
import { ActivityIndicator, FlatList } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { isWeb } from '../../../../auth/tokens';
import { useMyPosts } from '../../../../board/api';
import { PostRow } from '../../../../board/PostRow';
import { ActivityChips } from '../../../../board/ActivityChips';
import { Finished, ListLoading } from '../../../../ui/blocks';
import { Button, ErrorState, Header, Loading, Screen, goBackOr } from '../../../../ui/kit';

/** 이 동아리에 쓴 내 글 */
export default function MyClubPosts() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const me = useMe();
  const mine = useMyPosts('WRITTEN', clubId, !!me.data);
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  return (
    <Screen>
      <Header title={isWeb ? '내 활동' : '내 글'} onBack={() => goBackOr(`/clubs/${clubId}/activity`)} />
      <ActivityChips clubId={clubId} on="posts" />
      {mine.isPending ? (
        <ListLoading what="글을" />
      ) : !mine.data ? (
        <ErrorState message={messageOf(mine.error)} onRetry={() => void mine.refetch()} />
      ) : (
        <FlatList
          data={mine.data.pages.flatMap((p) => p.items)}
          keyExtractor={(m) => m.post.postId}
          renderItem={({ item: { post } }) => (
            <PostRow clubId={clubId} post={post} />
          )}
          onEndReached={isWeb ? undefined : () => mine.hasNextPage && !mine.isFetchingNextPage && mine.fetchNextPage()}
          ListEmptyComponent={<Finished icon="post" title="아직 쓴 글이 없어요">게시판에 쓴 글이 여기에 모여요.</Finished>}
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
