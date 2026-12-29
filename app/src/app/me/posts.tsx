import { Redirect, router } from 'expo-router';
import { useState } from 'react';
import { ActivityIndicator, FlatList } from 'react-native';
import { ApiError, messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { isWeb } from '../../auth/tokens';
import { useMyPosts, type PostSummary } from '../../board/api';
import { ago } from '../../reservation/seoul';
import { ListLoading, RetryLine } from '../../ui/blocks';
import { Badge, Button, ChipGroup, Empty, ErrorState, Header, Loading, Row, Screen } from '../../ui/kit';

const TYPES = [
  { value: 'WRITTEN', label: '쓴 글' },
  { value: 'COMMENTED', label: '댓글 단 글' },
  { value: 'LIKED', label: '좋아요한 게시글' },
] as const;

type Kind = (typeof TYPES)[number]['value'];

const EMPTY: Record<Kind, string> = {
  WRITTEN: '아직 쓴 글이 없어요',
  COMMENTED: '아직 댓글을 단 글이 없어요',
  LIKED: '아직 좋아요한 게시글이 없어요',
};

/** S-52 내 글 활동. 지금 부원인 동아리의 글만 */
export default function MyPostsScreen() {
  const me = useMe();
  if (me.isPending) return <Loading />;
  if (!me.data && me.isError)
    return (
      <Screen>
        <Header title="내 활동" />
        <ErrorState title="회원 정보를 불러오지 못했어요" message={messageOf(me.error)} onRetry={() => void me.refetch()} />
      </Screen>
    );
  if (!me.data) return <Redirect href="/login" />;
  return <MyPosts />;
}

function MyPosts() {
  const [kind, setKind] = useState<Kind>('WRITTEN');
  const mine = useMyPosts(kind);
  return (
    <Screen>
      <Header title="내 활동" />
      <ChipGroup options={isWeb ? TYPES : TYPES.filter((t) => t.value !== 'LIKED')} selected={[kind]} onPick={setKind} />
      {mine.isPending ? (
        <ListLoading what="글을" />
      ) : !mine.data ? (
        unsupported(mine.error) ? (
          <ErrorState title="아직 지원하지 않는 서버예요" message="서버가 아직 내 글 활동을 지원하지 않아요." />
        ) : (
          <ErrorState message={messageOf(mine.error)} onRetry={() => void mine.refetch()} />
        )
      ) : (
        <FlatList
          data={mine.data.pages.flatMap((p) => p.items)}
          keyExtractor={(m) => `${m.club.clubId}-${m.post.postId}`}
          renderItem={({ item: { club, post } }) => (
            <Row lines={2} subLines={2} title={post.title} sub={[club.name, boardOf(post), ago(post.createdAt), post.commentCount ? `댓글 ${post.commentCount}개` : undefined].filter(Boolean).join(', ')} right={post.kind === 'NOTICE' ? <Badge label="공지" /> : undefined} onPress={() => router.push(`/clubs/${club.clubId}/board/${post.postId}`)} />
          )}
          contentContainerStyle={{ flexGrow: 1 }}
          onEndReached={isWeb ? undefined : () => mine.hasNextPage && !mine.isFetchingNextPage && mine.fetchNextPage()}
          ListEmptyComponent={<Empty icon="post" title={EMPTY[kind]}>동아리 게시판의 글이 여기에 모여요.</Empty>}
          ListFooterComponent={
            isWeb && mine.hasNextPage ? (
              <Button variant="secondary" label="더보기" busy={mine.isFetchingNextPage} onPress={() => void mine.fetchNextPage()} />
            ) : mine.isFetchingNextPage ? (
              <ActivityIndicator />
            ) : mine.isError && !unsupported(mine.error) ? (
              <RetryLine what="글을" onRetry={() => void (mine.hasNextPage ? mine.fetchNextPage() : mine.refetch())} />
            ) : undefined
          }
          refreshing={mine.isRefetching && !mine.isFetchingNextPage}
          onRefresh={() => void mine.refetch()}
        />
      )}
    </Screen>
  );
}

/** 게시판 이름. 동아리가 정한 카테고리가 없으면 공지나 일반 */
const boardOf = (post: PostSummary) => post.category?.name ?? (post.kind === 'NOTICE' ? '공지' : '일반');

/** 앞 서버에는 이 주소가 없다 */
const unsupported = (error: unknown) => error instanceof ApiError && error.problem.status === 404;
