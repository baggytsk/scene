import { Redirect, router } from 'expo-router';
import { useState } from 'react';
import { ActivityIndicator, FlatList, View } from 'react-native';
import { ApiError, messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { isWeb } from '../../auth/tokens';
import { useLikedComments, useMyPosts, type LikedComment, type PostSummary } from '../../board/api';
import { useMyClubs } from '../../club/api';
import { ago } from '../../reservation/seoul';
import { ListLoading, RetryLine } from '../../ui/blocks';
import { Badge, Button, ChipGroup, Empty, ErrorState, Header, Loading, Row, Screen } from '../../ui/kit';
import { space } from '../../ui/tokens';
import { ProfileShell } from '../../me/ProfileShell';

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
      <ProfileShell><Screen wide={isWeb}>
        <Header title={isWeb ? '내 활동' : '내 글 활동'} />
        <ErrorState title="회원 정보를 불러오지 못했어요" message={messageOf(me.error)} onRetry={() => void me.refetch()} />
      </Screen></ProfileShell>
    );
  if (!me.data) return <Redirect href="/login" />;
  return <MyPosts />;
}

const LIKED_KINDS = [
  { value: 'POSTS', label: '좋아요한 게시글' },
  { value: 'COMMENTS', label: '좋아요한 댓글' },
] as const;

function MyPosts() {
  const [kind, setKind] = useState<Kind>('WRITTEN');
  const [likedKind, setLikedKind] = useState<(typeof LIKED_KINDS)[number]['value']>('POSTS');
  const mine = useMyPosts(kind);
  const showLikedComments = isWeb && kind === 'LIKED' && likedKind === 'COMMENTS';
  return (
    <ProfileShell><Screen wide={isWeb}>
      <Header title={isWeb ? '내 활동' : '내 글 활동'} />
      <ChipGroup
        options={isWeb ? [...TYPES, { value: 'JOINS' as const, label: '가입 신청 현황' }] : TYPES.filter((t) => t.value !== 'LIKED')}
        selected={[kind]}
        onPick={(v) => (v === 'JOINS' ? router.push('/me/clubs') : setKind(v))}
      />
      {isWeb && kind === 'LIKED' ? <ChipGroup options={LIKED_KINDS} selected={[likedKind]} onPick={setLikedKind} /> : null}
      {showLikedComments ? (
        <LikedComments />
      ) : mine.isPending ? (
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
          ListEmptyComponent={
            <Empty
              icon="post"
              title={EMPTY[kind]}
              action={
                isWeb ? <ToBoard /> : undefined
              }
            >
              동아리 게시판의 글이 여기에 모여요.
            </Empty>
          }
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
    </Screen></ProfileShell>
  );
}

/** 빈 목록에서 동아리 게시판으로. 동아리가 여럿이면 어느 게시판인지 고른다 (웹) */
function ToBoard() {
  const clubs = useMyClubs(true).data?.items?.filter((c) => c.status === 'ACTIVE');
  if (!clubs) return null;
  if (!clubs.length) return <Button label="동아리 찾기" onPress={() => router.navigate('/clubs')} />;
  return (
    <View style={{ gap: space.sm }}>
      {clubs.map((c) => (
        <Button key={c.clubId} variant={clubs.length > 1 ? 'secondary' : 'primary'} label={clubs.length > 1 ? `${c.name} 게시판 보기` : '게시판 보기'} onPress={() => router.push(`/clubs/${c.clubId}/board`)} />
      ))}
    </View>
  );
}

/** 좋아요한 댓글 (웹). 게시판 댓글과 행사 댓글을 함께 보여 주고 원글로 보낸다 */
function LikedComments() {
  const liked = useLikedComments();
  if (liked.isPending) return <ListLoading what="댓글을" />;
  if (!liked.data) {
    return unsupported(liked.error) ? (
      <ErrorState title="아직 지원하지 않는 서버예요" message="서버가 아직 좋아요한 댓글을 지원하지 않아요." />
    ) : (
      <ErrorState message={messageOf(liked.error)} onRetry={() => void liked.refetch()} />
    );
  }
  const open = (c: LikedComment) => {
    if (c.kind === 'EVENT' && c.eventId) router.push(`/events/${c.eventId}/comments`);
    else if (c.clubId && c.postId) router.push(`/clubs/${c.clubId}/board/${c.postId}`);
  };
  return (
    <FlatList
      data={liked.data.pages.flatMap((page) => page.items)}
      keyExtractor={(c) => `${c.kind}-${c.commentId}`}
      renderItem={({ item: c }) => (
        <Row
          lines={2}
          subLines={2}
          title={c.body}
          sub={[c.kind === 'EVENT' ? `${c.eventTitle ?? '행사'} 행사 댓글` : `${c.clubName ?? '동아리'} 게시판`, c.kind === 'EVENT' ? undefined : c.postTitle, ago(c.createdAt)]
            .filter(Boolean)
            .join(', ')}
          right={<Badge label="좋아요한 댓글" />}
          onPress={() => open(c)}
        />
      )}
      contentContainerStyle={{ flexGrow: 1 }}
      ListEmptyComponent={
        <Empty icon="post" title="아직 좋아요한 댓글이 없어요" action={<ToBoard />}>
          마음에 드는 댓글에 좋아요를 눌러 보세요.
        </Empty>
      }
      ListFooterComponent={
        liked.hasNextPage ? (
          <Button variant="secondary" label="더보기" busy={liked.isFetchingNextPage} onPress={() => void liked.fetchNextPage()} />
        ) : liked.isError && !unsupported(liked.error) ? (
          <RetryLine what="좋아요한 댓글을" onRetry={() => void (liked.hasNextPage ? liked.fetchNextPage() : liked.refetch())} />
        ) : undefined
      }
      refreshing={liked.isRefetching && !liked.isFetchingNextPage}
      onRefresh={() => void liked.refetch()}
    />
  );
}

/** 게시판 이름. 동아리가 정한 카테고리가 없으면 공지나 일반 */
const boardOf = (post: PostSummary) => post.category?.name ?? (post.kind === 'NOTICE' ? '공지' : '일반');

/** 앞 서버에는 이 주소가 없다 */
const unsupported = (error: unknown) => error instanceof ApiError && error.problem.status === 404;
