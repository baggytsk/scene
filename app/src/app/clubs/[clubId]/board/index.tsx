import { router, useFocusEffect } from 'expo-router';
import { useCallback, useState } from 'react';
import { ActivityIndicator, FlatList, ScrollView, View, useWindowDimensions } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { isWeb } from '../../../../auth/tokens';
import { useMarkBoardSeen, usePostCategories, usePosts, type BoardFilter } from '../../../../board/api';
import { PinnedPost, PostRow, PostTableHead, PostTableRow } from '../../../../board/PostRow';
import { useBoard } from '../../../../board/useBoard';
import { useKnowsNewFields } from '../../../../club/api';
import { Finished, ListLoading, UnderTabs } from '../../../../ui/blocks';
import { Button, Chip, ErrorState, FAB_SPACE, FloatingButton, Header, HeaderAction, IconButton, Note, Screen, SearchField, goBackOr, useDebounced } from '../../../../ui/kit'; 
import { space } from '../../../../ui/tokens';
import { RESET_SEARCH } from '../../../../ui/words';

const KINDS = [
  { value: 'ALL', label: '전체' },
  { value: 'NOTICE', label: '공지' },
  { value: 'GENERAL', label: '일반' },
] as const;

/** 서버 하한 */
const MIN_SEARCH = 2;

/** S-37 동아리 게시판. 고정 공지가 맨 위, 나머지는 최신순. 카테고리는 밑줄 탭으로 거른다 (웹은 칩) */
export default function BoardScreen() {
  const { clubId, active, blocked, canWrite, canNotice } = useBoard('게시판');
  // 표는 서브 사이드바를 빼고도 제목이 들어가는 웹 넓은 화면에서만
  const table = useWindowDimensions().width > 1023 && isWeb;
  const [picked, setPicked] = useState<BoardFilter>('ALL');
  const categories = usePostCategories(clubId, active).data?.items ?? [];
  const filters: { value: BoardFilter; label: string }[] = [...KINDS, ...categories.map((c) => ({ value: c.categoryId, label: c.name }))];
  // 고른 카테고리가 그 사이 지워졌으면 전체로
  const kind = filters.some((f) => f.value === picked) ? picked : 'ALL';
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

  // 전체와 공지 목록에서만 고정 띠에 둔다. 고정 공지는 아래 목록에서 빼서 한 번만 보인다. 찾을 때는 결과를 가리지 않게 다른 글과 같은 줄
  const pinned = (kind === 'ALL' || kind === 'NOTICE') && !word ? (posts.data?.pages[0]?.pinned ?? []) : [];
  const onTop = new Set(pinned.map((p) => p.postId));
  // 고정 공지는 목록에도 또 온다
  const rows = (posts.data?.pages.flatMap((p) => p.items) ?? []).filter((p) => !onTop.has(p.postId));
  const write = canWrite || canNotice;
  const compose = () => router.push(`/clubs/${clubId}/board/new`);

  return (
    <Screen wide={table}>
      <Header title="게시판" onBack={() => goBackOr('/club')} right={<View style={{ flexDirection: 'row', alignItems: 'center' }}>{searchable ? <IconButton icon={q === undefined ? 'search' : 'close'} name={q === undefined ? '글 찾기' : '찾기 닫기'} onPress={() => setQ(q === undefined ? '' : undefined)} /> : null}{isWeb && write ? <HeaderAction label="글쓰기" onPress={compose} /> : null}</View>} />
      {q === undefined ? null : <SearchField autoFocus value={q} onChangeText={setQ} placeholder="제목, 본문" accessibilityLabel="제목, 본문으로 찾기" maxLength={50} />}
      {typed.length === 1 ? <Note>두 글자부터 찾을 수 있어요.</Note> : null}
      {isWeb ? (
        <ScrollView horizontal showsHorizontalScrollIndicator={false} style={{ flexGrow: 0, flexShrink: 0, marginHorizontal: -space.page }} contentContainerStyle={{ gap: space.sm, paddingHorizontal: space.page }}>
          {filters.map((f) => (
            <Chip key={f.value} label={f.label} on={f.value === kind} onPress={() => setPicked(f.value)} />
          ))}
        </ScrollView>
      ) : (
        <UnderTabs items={filters} value={kind} onChange={setPicked} />
      )}
      {posts.isPending ? (
        <ListLoading what="글을" />
      ) : !posts.data ? (
        <ErrorState message={messageOf(posts.error)} onRetry={() => void posts.refetch()} />
      ) : (
        <FlatList
          data={rows}
          keyExtractor={(p) => p.postId}
          ListHeaderComponent={
            pinned.length || (table && rows.length) ? (
              <View>
                {pinned.map((p) => (
                  <PinnedPost key={p.postId} clubId={clubId} post={p} />
                ))}
                {table && rows.length ? <PostTableHead /> : null}
              </View>
            ) : undefined
          }
          renderItem={({ item }) => (table ? <PostTableRow clubId={clubId} post={item} /> : <PostRow clubId={clubId} post={item} />)}
          onEndReached={isWeb ? undefined : () => posts.hasNextPage && !posts.isFetchingNextPage && posts.fetchNextPage()}
          keyboardShouldPersistTaps="handled"
          ListEmptyComponent={
            pinned.length ? undefined : word ? (
              <Finished icon="search" title="검색 결과가 없어요" action={<Button variant="secondary" label={RESET_SEARCH} onPress={() => setQ('')} />} />
            ) : (
              <Finished icon="post" title={kind === 'NOTICE' ? '아직 공지가 없어요' : '아직 글이 없어요'} action={write ? <Button label="글쓰기" onPress={compose} /> : undefined}>
                {write ? '첫 글을 남겨보세요.' : '새 글이 올라오면 여기에 보여요.'}
              </Finished>
            )
          }
          ListFooterComponent={
            isWeb ? (
              posts.hasNextPage ? (
                <Button variant="secondary" label="더보기" busy={posts.isFetchingNextPage} onPress={() => void posts.fetchNextPage()} />
              ) : rows.length ? (
                <Note>마지막 글이에요.</Note>
              ) : undefined
            ) : posts.isFetchingNextPage ? (
              <ActivityIndicator />
            ) : undefined
          }
          // 마지막 줄이 글쓰기 버튼에 가리지 않게
          contentContainerStyle={write ? { paddingBottom: FAB_SPACE } : undefined}
          refreshing={posts.isRefetching && !posts.isFetchingNextPage}
          onRefresh={() => void posts.refetch()}
        />
      )}
      {!isWeb && write && rows.length + pinned.length ? <FloatingButton icon="edit" label="글쓰기" onPress={compose} /> : null}
    </Screen>
  );
}
