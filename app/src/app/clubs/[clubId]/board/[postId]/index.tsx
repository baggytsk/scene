import { router, useLocalSearchParams } from 'expo-router';
import { useRef, useState } from 'react';
import { Pressable, View } from 'react-native';
import { PhotoPager } from '../../../../../PhotoPager';
import { messageOf } from '../../../../../api/errors';
import type { components } from '../../../../../api/schema';
import { useMe } from '../../../../../auth/session';
import { usePost, usePostActions, usePostCommentActions, usePostComments, type PostDetail } from '../../../../../board/api';
import { authorName, isGone, scheduleLabel } from '../../../../../board/labels';
import { ago } from '../../../../../reservation/seoul';
import { useBoard } from '../../../../../board/useBoard';
import { CommentInput, CommentList, type CommentItem } from '../../../../../comment/CommentList';
import { Button, Card, CardSub, Empty, ErrorState, Header, Icon, IconButton, Loading, Row, Screen, Sheet, Sub, Text, Title, confirm, goBackOr, notify } from '../../../../../ui/kit';
import { color, size, space, type } from '../../../../../ui/tokens';

const fail = (e: unknown) => notify('다시 해 주세요', messageOf(e));

/** S-38 글 상세 + 댓글. 알림(새 공지 · 댓글 · 일정 바뀜)이 여기로 온다 */
export default function PostScreen() {
  const { postId } = useLocalSearchParams<{ postId: string }>();
  const { clubId, blocked, canWrite, canNotice } = useBoard('글');
  const me = useMe();
  const post = usePost(clubId, postId);
  const comments = usePostComments(clubId, postId);
  const { create, remove, like } = usePostCommentActions(clubId, postId);
  const [replyTo, setReplyTo] = useState<CommentItem | null>(null);
  const [sent, setSent] = useState(0);
  const failedPhotos = useRef(new Set<string>());
  const [menu, setMenu] = useState(false);
  const board = `/clubs/${clubId}/board` as const;

  if (blocked) return blocked;
  if (post.isPending || comments.isPending || me.isPending) return <Loading />;
  const p = post.data;
  // 보는 사이 지워졌으면 남은 옛 글 대신 지워졌다고 알린다
  if (!p || isGone(post.error)) {
    return (
      <Screen>
        <Header title="글" onBack={() => goBackOr(board)} />
        {isGone(post.error) ? (
          <Empty title="삭제된 내용이에요" action={<Button variant="secondary" label="게시판으로" onPress={() => router.replace(board)} />} />
        ) : (
          <ErrorState message={messageOf(post.error)} onRetry={() => void post.refetch()} />
        )}
      </Screen>
    );
  }

  /** 사진 주소는 길어야 12분 산다. 만료됐으면 글을 다시 받아 새 주소로 연다 (같은 주소로는 한 번만) */
  const reloadPhotos = (url: string) => {
    if (failedPhotos.current.has(url)) return;
    failedPhotos.current.add(url);
    void post.refetch();
  };
  const myId = me.data?.publicId;
  const mine = !!myId && p.author.userId === myId;
  const actions = { edit: mine && (p.kind === 'NOTICE' ? canNotice : canWrite), pin: p.kind === 'NOTICE' && canNotice, remove: mine || canNotice };

  const toItem = (c: components['schemas']['CommentView']): CommentItem => ({
    commentId: c.commentId,
    body: c.body,
    name: c.author ? authorName(c.author) : undefined,
    removable: canNotice || (!!myId && c.author?.userId === myId),
    tag: c.author?.roleName,
    createdAt: c.createdAt,
    deleted: c.deleted,
    likeCount: c.likeCount,
    likedByMe: c.likedByMe,
    replies: c.replies.map(toItem),
  });
  const send = async (body: string) => {
    try {
      await create.mutateAsync({ body, parentId: replyTo?.commentId });
      if (!replyTo) setSent((n) => n + 1);
      setReplyTo(null);
      return true;
    } catch (e) {
      fail(e);
      return false;
    }
  };

  return (
    <Screen footer={canWrite ? <CommentInput replyTo={replyTo} onCancelReply={() => setReplyTo(null)} onSend={send} /> : <Sub>댓글을 쓸 권한이 없어요</Sub>}>
      <Header
        title={p.kind === 'NOTICE' ? '공지' : '글'}
        onBack={() => goBackOr(board)}
        right={actions.edit || actions.pin || actions.remove ? <IconButton icon="more" name="더 보기" onPress={() => setMenu(true)} /> : undefined}
      />
      <CommentList
        sent={sent}
        header={<PostBody clubId={clubId} post={p} onPhotoError={reloadPhotos} />}
        items={(comments.data?.items ?? []).map(toItem)}
        empty={comments.data ? '아직 댓글이 없어요' : '댓글을 불러오지 못했어요. 아래로 당겨 다시 불러와 주세요.'}
        refreshing={post.isRefetching || comments.isRefetching}
        onRefresh={() => void Promise.all([post.refetch(), comments.refetch()])}
        onReply={canWrite ? setReplyTo : undefined}
        onLike={(c) => like.mutate({ commentId: c.commentId, on: !c.likedByMe }, { onError: fail })}
        onDelete={(c) => {
          if (replyTo?.commentId === c.commentId) setReplyTo(null);
          remove.mutate(c.commentId, { onError: fail });
        }}
      />
      {menu ? <PostMenu clubId={clubId} post={p} mine={mine} actions={actions} onClose={() => setMenu(false)} /> : null}
    </Screen>
  );
}

function PostBody({ clubId, post: p, onPhotoError }: { clubId: string; post: PostDetail; onPhotoError: (url: string) => void }) {
  const { like } = usePostActions(clubId, p.postId);
  const heart = p.likedByMe ? color.danger : color.faint;
  return (
    <View style={{ gap: space.lg, paddingBottom: space.md, borderBottomWidth: 1, borderBottomColor: color.line }}>
      <View style={{ gap: space.sm }}>
        <Title>{p.title}</Title>
        <Sub>
          {[authorName(p.author), p.author.roleName, p.pinned ? '고정 공지' : p.kind === 'NOTICE' ? '공지' : undefined, ago(p.createdAt), p.editedAt ? '고침' : undefined].filter(Boolean).join(', ')}
        </Sub>
      </View>
      {p.schedule ? (
        <Card>
          <Text style={type.bodyStrong}>{scheduleLabel(p.schedule)}</Text>
          {p.schedule.place ? <CardSub>{p.schedule.place}</CardSub> : null}
        </Card>
      ) : null}
      <Text selectable style={[type.label, { lineHeight: 22, color: color.sub }]}>
        {p.body}
      </Text>
      <PhotoPager photos={p.photos} label="첨부 사진" onError={onPhotoError} />
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.lg }}>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel={`글 좋아요 ${p.likeCount}개${p.likedByMe ? ', 누름' : ''}`}
          onPress={() => like.mutate(!p.likedByMe, { onError: fail })}
          style={{ flexDirection: 'row', alignItems: 'center', gap: space.sm, minHeight: size.touch }}
        >
          <Icon name="heart" size={size.iconSm} color={heart} />
          <Text style={type.bodyStrong}>{`좋아요 ${p.likeCount}`}</Text>
        </Pressable>
        <Text style={type.bodyStrong}>{`댓글 ${p.commentCount}`}</Text>
      </View>
    </View>
  );
}

/** 고치기 · 고정 · 지우기. 실패하면 시트를 닫지 않는다 */
function PostMenu({ clubId, post: p, mine, actions, onClose }: { clubId: string; post: PostDetail; mine: boolean; actions: { edit: boolean; pin: boolean; remove: boolean }; onClose: () => void }) {
  const { pin, remove } = usePostActions(clubId, p.postId);
  const doRemove = async () => {
    const note = mine ? '댓글도 함께 사라지고 되돌릴 수 없어요.' : '댓글도 함께 사라지고 되돌릴 수 없어요. 글쓴이에게 지웠다고 알려요.';
    if (!(await confirm('글을 지울까요?', note, '지우기'))) return;
    remove.mutate(undefined, {
      onError: fail,
      onSuccess: () => {
        onClose();
        goBackOr(`/clubs/${clubId}/board`);
      },
    });
  };
  return (
    <Sheet title={p.kind === 'NOTICE' ? '공지' : '글'} onClose={onClose}>
      <View>
        {actions.edit ? (
          <Row
            title="고치기"
            onPress={() => {
              onClose();
              router.push(`/clubs/${clubId}/board/${p.postId}/edit`);
            }}
          />
        ) : null}
        {actions.pin ? <Row title={p.pinned ? '고정 풀기' : '목록 맨 위에 고정'} onPress={() => !pin.isPending && pin.mutate(!p.pinned, { onError: fail, onSuccess: onClose })} /> : null}
        {actions.remove ? <Row title="지우기" onPress={() => !remove.isPending && void doRemove()} /> : null}
      </View>
    </Sheet>
  );
}
