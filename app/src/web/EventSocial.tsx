import { useEffect, useRef, useState } from 'react';
import { messageOf } from '../api/errors';
import { loginThenReturn } from '../auth/returnTo';
import { commentTarget, type CommentItem } from '../comment/CommentList';
import { useEventCommentActions, useEventComments, type EventDetail } from '../event/api';
import { eventCommentItem } from '../event/comment';
import { ago } from '../reservation/seoul';
import { ask, toast } from './dialog';
import { Icon } from './Icon';
import { Failed, Loading } from './parts';
import { ReportDialog } from './ReportDialog';

const PAGE = 20;
const MAX = 1000;

/** 행사 상세 아래의 좋아요 수와 댓글. 취소된 행사는 읽기만 한다 */
export function EventSocial({ event: e, myId, focus }: { event: EventDetail; myId?: string; focus?: boolean }) {
  const comments = useEventComments(e.eventId);
  const { create, remove, like } = useEventCommentActions(e.eventId);
  const [shown, setShown] = useState(PAGE);
  const [replyTo, setReplyTo] = useState<CommentItem | null>(null);
  const [reporting, setReporting] = useState<CommentItem | null>(null);
  const [body, setBody] = useState('');
  const section = useRef<HTMLElement>(null);
  const input = useRef<HTMLTextAreaElement>(null);
  const items = (comments.data?.items ?? []).map((c) => eventCommentItem(c, myId));
  const open = e.status === 'PUBLISHED';
  const login = () => loginThenReturn(`/events/${e.eventId}/comments`);
  const fail = (error: unknown) => toast(messageOf(error));

  const ready = comments.isSuccess;
  useEffect(() => {
    if (focus && ready) section.current?.scrollIntoView();
  }, [focus, ready]);

  const send = async () => {
    const text = body.trim();
    if (!text) return;
    try {
      await create.mutateAsync({ body: text, parentId: replyTo?.commentId });
      setBody('');
      setReplyTo(null);
      // 새 댓글은 맨 아래에 붙는다
      if (!replyTo) setShown(Number.MAX_SAFE_INTEGER);
    } catch (error) {
      fail(error);
    }
  };
  const acts = {
    onReply: open
      ? (c: CommentItem) => {
          if (!myId) return login();
          setReplyTo(c);
          input.current?.focus();
        }
      : undefined,
    onLike: open ? (c: CommentItem) => (myId ? like.mutate({ commentId: c.commentId, on: !c.likedByMe }, { onError: fail }) : login()) : undefined,
    onDelete: async (c: CommentItem) => {
      if (!(await ask('댓글을 삭제할까요?', '삭제하면 되돌릴 수 없어요.', '삭제하기', 'danger'))) return;
      if (replyTo?.commentId === c.commentId) setReplyTo(null);
      remove.mutate(c.commentId, { onError: fail });
    },
    onReport: (c: CommentItem) => (myId ? setReporting(c) : login()),
  };

  return (
    <section ref={section} className="social" aria-label="좋아요와 댓글">
      <div className="social-head">
        <h2>좋아요와 댓글</h2>
        <span className="social-count">
          <Icon name="heart" size={18} />
          {`좋아요 ${e.likeCount}`}
        </span>
        <span className="social-count">
          <Icon name="comment" size={18} />
          {`댓글 ${e.commentCount}`}
        </span>
        {items.length > shown ? (
          <button className="textbtn" type="button" onClick={() => setShown(Number.MAX_SAFE_INTEGER)}>
            댓글 모두 보기
          </button>
        ) : null}
      </div>
      {comments.isPending ? <Loading what="댓글을" /> : null}
      {comments.isError ? <Failed error={comments.error} onRetry={() => void comments.refetch()} /> : null}
      {ready && !items.length ? <p className="comment comment-body">{open ? '아직 댓글이 없어요. 첫 댓글을 남겨 보세요.' : '댓글이 없어요.'}</p> : null}
      {items.slice(0, shown).map((c) => (
        <Comment key={c.commentId} comment={c} {...acts} />
      ))}
      {items.length > shown ? (
        <div className="loadmore">
          <span aria-live="polite">{`댓글 ${items.length}개 중 ${shown}개를 보여줘요`}</span>
          <button className="secondary" type="button" onClick={() => setShown((n) => n + PAGE)}>
            댓글 더 보기
          </button>
        </div>
      ) : null}
      <div className="comment-form">
        {!open ? (
          <p className="comment-note">취소된 행사라 댓글을 쓸 수 없어요</p>
        ) : !myId ? (
          <button className="secondary" type="button" onClick={login}>
            로그인하고 댓글 쓰기
          </button>
        ) : (
          <form
            onSubmit={(event) => {
              event.preventDefault();
              void send();
            }}
          >
            {replyTo ? (
              <p className="comment-note">
                {`${replyTo.name ?? '(탈퇴한 회원)'}님에게 답글`}
                <button className="textbtn" type="button" onClick={() => setReplyTo(null)}>
                  답글 그만두기
                </button>
              </p>
            ) : e.source ? (
              <p className="comment-note">주최자가 이 댓글을 보지 못할 수 있어요</p>
            ) : null}
            <div className="comment-input">
              <textarea ref={input} rows={1} maxLength={MAX} aria-label={replyTo ? '답글 입력' : '댓글 입력'} placeholder={replyTo ? '답글을 입력해 주세요' : '댓글을 입력해 주세요'} value={body} onChange={(event) => setBody(event.target.value)} />
              <button className="primary" type="submit" disabled={!body.trim() || create.isPending}>
                등록
              </button>
            </div>
          </form>
        )}
      </div>
      {reporting ? <ReportDialog title="댓글 신고" target={commentTarget(reporting, 'EVENT_COMMENT')} onClose={() => setReporting(null)} /> : null}
    </section>
  );
}

type Acts = {
  onReply?: (c: CommentItem) => void;
  onLike?: (c: CommentItem) => void;
  onDelete: (c: CommentItem) => void;
  onReport: (c: CommentItem) => void;
};

function Comment({ comment: c, ...acts }: Acts & { comment: CommentItem }) {
  const { onReply, onLike, onDelete, onReport } = acts;
  const hidden = c.blocked ? '차단한 회원의 댓글이에요' : c.deleted ? '삭제된 댓글이에요' : undefined;
  return (
    <div className="comment">
      {hidden ? (
        <p className="comment-body">{hidden}</p>
      ) : (
        <>
          <p className="comment-name">
            {c.name ?? '(탈퇴한 회원)'}
            {c.tag ? <span className="tag">{c.tag}</span> : null}
            <time dateTime={c.createdAt}>{ago(c.createdAt)}</time>
          </p>
          <p className="comment-body prose">{c.body}</p>
          <div className="comment-acts">
            {onLike ? (
              <button className="textbtn" type="button" aria-pressed={c.likedByMe} onClick={() => onLike(c)}>
                {c.likeCount ? `좋아요 ${c.likeCount}` : '좋아요'}
              </button>
            ) : null}
            {onReply ? (
              <button className="textbtn" type="button" onClick={() => onReply(c)}>
                답글
              </button>
            ) : null}
            {c.removable ? (
              <button className="textbtn" type="button" onClick={() => onDelete(c)}>
                삭제
              </button>
            ) : null}
            {c.mine ? null : (
              <button className="textbtn" type="button" onClick={() => onReport(c)}>
                댓글 신고
              </button>
            )}
          </div>
        </>
      )}
      {c.replies.map((r) => (
        <Comment key={r.commentId} comment={r} {...acts} onReply={undefined} />
      ))}
    </div>
  );
}
