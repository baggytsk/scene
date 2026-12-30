import { useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { messageOf } from '../api/errors';
import { loginThenReturn } from '../auth/returnTo';
import { useMe } from '../auth/session';
import { CommentInput, CommentList, type CommentItem, type Sent } from '../comment/CommentList';
import { useEvent, useEventCommentActions, useEventComments } from '../event/api';
import { eventCommentItem } from '../event/comment';
import { isClass } from '../event/codes';
import { ended } from '../event/detail';
import { Button, Empty, ErrorState, Header, Loading, Note, Screen, goBackOr, notify } from '../ui/kit';

/** 행사 댓글 (FN-69). 읽기는 누구나, 취소 · 끝난 행사는 보기만 */
export default function EventComments() {
  const { eventId } = useLocalSearchParams<{ eventId: string }>();
  const me = useMe();
  const event = useEvent(eventId);
  const comments = useEventComments(eventId);
  const { create, remove, like } = useEventCommentActions(eventId);
  const [replyTo, setReplyTo] = useState<CommentItem | null>(null);
  const [sent, setSent] = useState<Sent>();

  if (comments.isPending || event.isPending) return <Loading />;
  const failed = comments.error ?? event.error;
  if (failed) {
    return (
      <Screen explore>
        <Header title="댓글" />
        <ErrorState message={messageOf(failed)} onRetry={() => void Promise.all([comments.refetch(), event.refetch()])} />
      </Screen>
    );
  }

  const login = () => loginThenReturn(`/events/${eventId}/comments`);
  const open = event.data?.status === 'PUBLISHED' && !ended(event.data);
  const fail = (e: unknown) => notify('다시 해 주세요', messageOf(e));

  const send = async (body: string) => {
    try {
      await create.mutateAsync({ body, parentId: replyTo?.commentId });
      setSent({ parentId: replyTo?.commentId });
      setReplyTo(null);
      return true;
    } catch (e) {
      fail(e);
      return false;
    }
  };

  return (
    <Screen
      explore
      bar
      footer={
        !open ? (
          <Note>
            {event.data?.status === 'CANCELED'
              ? '취소된 행사라 댓글을 쓸 수 없어요'
              : event.data && ended(event.data)
                ? isClass(event.data.kinds)
                  ? '종료된 클래스라 댓글을 쓸 수 없어요'
                  : '지난 행사라 댓글을 쓸 수 없어요'
                : '공개된 행사에만 댓글을 쓸 수 있어요'}
          </Note>
        ) : me.data ? (
          <>
            {event.data?.source ? <Note>주최자가 이 댓글을 보지 못할 수 있어요</Note> : null}
            <CommentInput replyTo={replyTo} onCancelReply={() => setReplyTo(null)} onSend={send} />
          </>
        ) : (
          <Button label="로그인하고 댓글 쓰기" onPress={login} />
        )
      }
    >
      <Header title={`댓글 ${event.data?.commentCount ?? 0}`} onBack={() => goBackOr(`/events/${eventId}`)} />
      <CommentList
        sent={sent}
        items={(comments.data?.items ?? []).map((c) => eventCommentItem(c, me.data?.publicId))}
        empty={<Empty title="아직 댓글이 없어요">{open ? '첫 댓글을 남겨보세요' : undefined}</Empty>}
        refreshing={comments.isRefetching}
        onRefresh={() => void comments.refetch()}
        onReply={open ? (me.data ? setReplyTo : login) : undefined}
        onLike={open ? (c) => (me.data ? like.mutate({ commentId: c.commentId, on: !c.likedByMe }, { onError: fail }) : login()) : undefined}
        onDelete={(c) => {
          if (replyTo?.commentId === c.commentId) setReplyTo(null);
          remove.mutate(c.commentId, { onError: fail });
        }}
        kind="EVENT_COMMENT"
        onLogin={me.data ? undefined : login}
      />
    </Screen>
  );
}
