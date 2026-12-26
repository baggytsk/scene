import { router } from 'expo-router';
import { useState } from 'react';
import { ActivityIndicator, FlatList, ScrollView } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { usePostCategories, usePosts, type BoardFilter, type PostSummary } from '../../../../board/api';
import { postSub } from '../../../../board/labels';
import { useBoard } from '../../../../board/useBoard';
import { ListLoading } from '../../../../ui/blocks';
import { Button, Chip, Empty, ErrorState, FAB_SPACE, FloatingButton, Header, Row, Screen, Segmented, goBackOr } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

const KINDS = [
  { value: 'ALL', label: '전체' },
  { value: 'NOTICE', label: '공지' },
] as const;

/** S-37 동아리 공지 · 게시판. 고정 공지가 맨 위, 나머지는 최신순. 동아리가 정한 카테고리가 있으면 칩으로 거른다 */
export default function BoardScreen() {
  const { clubId, active, blocked, canWrite, canNotice } = useBoard('공지, 게시판');
  const [picked, setPicked] = useState<BoardFilter>('ALL');
  const categories = usePostCategories(clubId, active).data?.items ?? [];
  const filters: { value: BoardFilter; label: string }[] = [...KINDS, { value: 'GENERAL', label: '일반' }, ...categories.map((c) => ({ value: c.categoryId, label: c.name }))];
  // 고른 카테고리가 그 사이 지워졌으면 전체로
  const kind = (categories.length ? filters : KINDS).some((f) => f.value === picked) ? picked : 'ALL';
  const posts = usePosts(clubId, kind, active);
  if (blocked) return blocked;

  const pinned = posts.data?.pages[0]?.pinned ?? [];
  const onTop = new Set(pinned.map((p) => p.postId));
  // 고정 공지는 목록에도 또 온다
  const rows = [...pinned, ...(posts.data?.pages.flatMap((p) => p.items) ?? []).filter((p) => !onTop.has(p.postId))];
  const write = canWrite || canNotice;
  const compose = () => router.push(`/clubs/${clubId}/board/new`);

  return (
    <Screen>
      <Header title="공지, 게시판" onBack={() => goBackOr('/club')} />
      {categories.length ? (
        <ScrollView horizontal showsHorizontalScrollIndicator={false} style={{ flexGrow: 0, flexShrink: 0 }} contentContainerStyle={{ gap: space.sm }}>
          {filters.map((f) => (
            <Chip key={f.value} label={f.label} on={f.value === kind} onPress={() => setPicked(f.value)} />
          ))}
        </ScrollView>
      ) : (
        <Segmented options={KINDS} value={kind === 'NOTICE' ? 'NOTICE' : 'ALL'} onChange={setPicked} />
      )}
      {posts.isPending ? (
        <ListLoading what="글을" />
      ) : !posts.data ? (
        <ErrorState message={messageOf(posts.error)} onRetry={() => void posts.refetch()} />
      ) : (
        <FlatList
          data={rows}
          keyExtractor={(p) => p.postId}
          renderItem={({ item }) => <PostRow clubId={clubId} post={item} />}
          onEndReached={() => posts.hasNextPage && !posts.isFetchingNextPage && posts.fetchNextPage()}
          ListEmptyComponent={
            <Empty title={kind === 'NOTICE' ? '아직 공지가 없어요' : '아직 글이 없어요'} action={write ? <Button label="글쓰기" onPress={compose} /> : undefined}>
              {write ? '첫 공지나 연습 이야기를 올려보세요.' : '새 글이 올라오면 여기에 보여요.'}
            </Empty>
          }
          ListFooterComponent={posts.isFetchingNextPage ? <ActivityIndicator /> : undefined}
          // 마지막 줄이 글쓰기 버튼에 가리지 않게
          contentContainerStyle={write ? { paddingBottom: FAB_SPACE } : undefined}
          refreshing={posts.isRefetching && !posts.isFetchingNextPage}
          onRefresh={() => void posts.refetch()}
        />
      )}
      {write && rows.length ? <FloatingButton label="글쓰기" onPress={compose} /> : null}
    </Screen>
  );
}

function PostRow({ clubId, post }: { clubId: string; post: PostSummary }) {
  return <Row title={post.title} sub={postSub(post)} right={null} onPress={() => router.push(`/clubs/${clubId}/board/${post.postId}`)} />;
}
