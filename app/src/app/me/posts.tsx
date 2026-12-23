import { Redirect, router } from 'expo-router';
import { useState } from 'react';
import { ActivityIndicator, FlatList } from 'react-native';
import { messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { useMyPosts, type MyPostType } from '../../board/api';
import { ago } from '../../reservation/seoul';
import { ListLoading } from '../../ui/blocks';
import { Badge, Empty, ErrorState, Header, Loading, Row, Screen, Segmented } from '../../ui/kit';

const TYPES = [
  { value: 'WRITTEN', label: '내가 쓴 글' },
  { value: 'LIKED', label: '좋아요' },
  { value: 'COMMENTED', label: '댓글' },
] as const;

const EMPTY: Record<MyPostType, string> = {
  WRITTEN: '아직 쓴 글이 없어요',
  LIKED: '아직 좋아요한 글이 없어요',
  COMMENTED: '아직 댓글을 단 글이 없어요',
};

/** S-52 내 글 활동. 지금 부원인 동아리의 글만 */
export default function MyPostsScreen() {
  const me = useMe();
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  return <MyPosts />;
}

function MyPosts() {
  const [kind, setKind] = useState<MyPostType>('WRITTEN');
  const mine = useMyPosts(kind);
  return (
    <Screen>
      <Header title="내 글 활동" />
      <Segmented options={TYPES} value={kind} onChange={setKind} />
      {mine.isPending ? (
        <ListLoading what="글을" />
      ) : !mine.data ? (
        <ErrorState message={messageOf(mine.error)} onRetry={() => void mine.refetch()} />
      ) : (
        <FlatList
          data={mine.data.pages.flatMap((p) => p.items)}
          keyExtractor={(m) => m.post.postId}
          renderItem={({ item: { club, post } }) => (
            <Row title={post.title} sub={[club.name, ago(post.createdAt), post.commentCount ? `댓글 ${post.commentCount}개` : undefined].filter(Boolean).join(', ')} right={post.kind === 'NOTICE' ? <Badge label="공지" /> : undefined} onPress={() => router.push(`/clubs/${club.clubId}/board/${post.postId}`)} />
          )}
          onEndReached={() => mine.hasNextPage && !mine.isFetchingNextPage && mine.fetchNextPage()}
          ListEmptyComponent={<Empty title={EMPTY[kind]}>동아리 게시판의 글이 여기에 모여요.</Empty>}
          ListFooterComponent={mine.isFetchingNextPage ? <ActivityIndicator /> : undefined}
          refreshing={mine.isRefetching && !mine.isFetchingNextPage}
          onRefresh={() => void mine.refetch()}
        />
      )}
    </Screen>
  );
}
