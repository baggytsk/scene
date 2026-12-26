import { router, useFocusEffect } from 'expo-router';
import { useCallback, useState } from 'react';
import { ActivityIndicator, FlatList, ScrollView } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useMarkBoardSeen, usePostCategories, usePosts, type BoardFilter, type PostSummary } from '../../../../board/api';
import { postSub } from '../../../../board/labels';
import { useBoard } from '../../../../board/useBoard';
import { useKnowsNewFields } from '../../../../club/api';
import { ListLoading } from '../../../../ui/blocks';
import { Button, Chip, Empty, ErrorState, FAB_SPACE, FloatingButton, Header, IconButton, Note, Row, Screen, SearchField, Segmented, goBackOr, useDebounced } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

const KINDS = [
  { value: 'ALL', label: '전체' },
  { value: 'NOTICE', label: '공지' },
] as const;

/** 서버 하한 */
const MIN_SEARCH = 2;

/** S-37 동아리 공지 · 게시판. 고정 공지가 맨 위, 나머지는 최신순. 동아리가 정한 카테고리가 있으면 칩으로 거른다 */
export default function BoardScreen() {
  const { clubId, active, blocked, canWrite, canNotice } = useBoard('공지, 게시판');
  const [picked, setPicked] = useState<BoardFilter>('ALL');
  const categories = usePostCategories(clubId, active).data?.items ?? [];
  const filters: { value: BoardFilter; label: string }[] = [...KINDS, { value: 'GENERAL', label: '일반' }, ...categories.map((c) => ({ value: c.categoryId, label: c.name }))];
  // 고른 카테고리가 그 사이 지워졌으면 전체로
  const kind = (categories.length ? filters : KINDS).some((f) => f.value === picked) ? picked : 'ALL';
  // 앞 서버는 찾을 말을 모르고 전체를 돌려준다: 새 글 수가 오는 서버에서만 찾기를 보인다
  const searchable = useKnowsNewFields(clubId, active);
  const [q, setQ] = useState<string>();
  const typed = q?.trim() ?? '';
  const settled = useDebounced(typed);
  const word = typed.length >= MIN_SEARCH && settled.length >= MIN_SEARCH ? settled : '';
  const posts = usePosts(clubId, kind, active, word);

  // 전체 목록의 첫 쪽을 보고 있을 때만, 받은 가장 새 글까지 봤다고 남긴다
  const markSeen = useMarkBoardSeen(clubId);
  const newest = kind === 'ALL' && !word ? posts.data?.pages[0]?.items[0]?.postId : undefined;
  useFocusEffect(
    useCallback(() => {
      if (newest) markSeen(newest);
    }, [newest, markSeen]),
  );
  if (blocked) return blocked;

  const pinned = posts.data?.pages[0]?.pinned ?? [];
  const onTop = new Set(pinned.map((p) => p.postId));
  // 고정 공지는 목록에도 또 온다
  const rows = [...pinned, ...(posts.data?.pages.flatMap((p) => p.items) ?? []).filter((p) => !onTop.has(p.postId))];
  const write = canWrite || canNotice;
  const compose = () => router.push(`/clubs/${clubId}/board/new`);

  return (
    <Screen>
      <Header title="공지, 게시판" onBack={() => goBackOr('/club')} right={searchable ? <IconButton icon={q === undefined ? 'search' : 'close'} name={q === undefined ? '글 찾기' : '찾기 닫기'} onPress={() => setQ(q === undefined ? '' : undefined)} /> : undefined} />
      {q === undefined ? null : <SearchField autoFocus value={q} onChangeText={setQ} placeholder="제목, 본문" accessibilityLabel="제목, 본문으로 찾기" maxLength={50} />}
      {typed.length === 1 ? <Note>두 글자부터 찾을 수 있어요.</Note> : null}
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
          keyboardShouldPersistTaps="handled"
          ListEmptyComponent={word ? <Empty title="찾는 글이 없어요">다른 말로 찾아보세요.</Empty> :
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
