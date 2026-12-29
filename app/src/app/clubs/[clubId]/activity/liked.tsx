import { Redirect, useLocalSearchParams } from 'expo-router';
import { FlatList } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { useMyPosts } from '../../../../board/api';
import { PostRow } from '../../../../board/PostRow';
import { ActivityChips } from '../../../../board/ActivityChips';
import { Finished, ListLoading } from '../../../../ui/blocks';
import { Button, ErrorState, Header, Loading, Screen, goBackOr } from '../../../../ui/kit';

/** 이 동아리에서 좋아요한 게시글 */
export default function MyClubLikedPosts() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const me = useMe();
  const mine = useMyPosts('LIKED', clubId, !!me.data);
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  return (
    <Screen>
      <Header title="내 활동" onBack={() => goBackOr(`/clubs/${clubId}/activity`)} />
      <ActivityChips clubId={clubId} on="liked" />
      {mine.isPending ? (
        <ListLoading what="글을" />
      ) : !mine.data ? (
        <ErrorState message={messageOf(mine.error)} onRetry={() => void mine.refetch()} />
      ) : (
        <FlatList
          data={mine.data.pages.flatMap((p) => p.items)}
          keyExtractor={(m) => m.post.postId}
          renderItem={({ item: { post } }) => <PostRow clubId={clubId} post={post} />}
          ListEmptyComponent={<Finished icon="heart" title="아직 좋아요한 게시글이 없어요">게시판에서 좋아요한 글이 여기에 모여요.</Finished>}
          ListFooterComponent={
            mine.hasNextPage ? <Button variant="secondary" label="더보기" busy={mine.isFetchingNextPage} onPress={() => void mine.fetchNextPage()} /> : undefined
          }
          refreshing={mine.isRefetching && !mine.isFetchingNextPage}
          onRefresh={() => void mine.refetch()}
        />
      )}
    </Screen>
  );
}
