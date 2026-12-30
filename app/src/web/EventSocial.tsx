import { useEffect, useRef, useState } from 'react';
import { messageOf } from '../api/errors';
import { loginThenReturn } from '../auth/returnTo';
import { commentTarget, type CommentItem } from '../comment/CommentList';
import { useEventCommentActions, useEventComments, type EventDetail } from '../event/api';
import { isClass } from '../event/codes';
import { ended } from '../event/detail';
import { eventCommentItem } from '../event/comment';
import { toggled } from '../event/filter';
import { ago } from '../reservation/seoul';
import { ask, toast } from './dialog';
import { Icon } from './Icon';
import { Avatar, Failed, Loading } from './parts';
import { ReportDialog } from './ReportDialog';

const FIRST = 2;
const PAGE = 20;
const MAX = 1000;

/** 행사 상세 아래의 좋아요 수와 댓글. 취소 · 끝난 행사는 읽기만 한다 (내 댓글 지우기 · 신고는 그대로) */
export function EventSocial({ event: e, myId, focus }: { event: EventDetail; myId?: string; focus?: boolean }) {
  const comments = useEventComments(e.eventId);
  const { create, remove, like } = useEventCommentActions(e.eventId);
  const [shown, setShown] = useState(FIRST);
  /** 답글을 펼친 댓글 */
  const [opened, setOpened] = useState<string[]>([]);
  const [replyTo, setReplyTo] = useState<CommentItem | null>(null);
  const [reporting, setReporting] = useState<CommentItem | null>(null);
  const [body, setBody] = useState('');
  const section = useRef<HTMLElement>(null);
  const input = useRef<HTMLTextAreaElement>(null);
  const items = (comments.data?.items ?? []).map((c) => eventCommentItem(c, myId));
  const open = e.status === 'PUBLISHED' && !ended(e);
  const closedNote = e.status === 'CANCELED' ? '취소된 행사라 댓글을 쓸 수 없어요' : isClass(e.kinds) ? '종료된 클래스라 댓글을 쓸 수 없어요' : '지난 행사라 댓글을 쓸 수 없어요';
  const login = () => loginThenReturn(`/events/${e.eventId}/comments`);
  const fail = (error: unknown) => toast(messageOf(error));

  const draftKey = `scene.commentDraft.${e.eventId}`;
  const askedDraft = useRef(false);
  // 게스트가 적던 댓글은 로그인 뒤 가져올지 묻고 복원한다. 자동 등록은 하지 않는다
  useEffect(() => {
    if (askedDraft.current) return;
    let draft: string | null = null;
    try {
      draft = window.sessionStorage.getItem(draftKey);
    } catch {
      draft = null;
    }
    if (!draft) return;
    if (!myId) {
      setBody((now) => now || draft!);
      return;
    }
    askedDraft.current = true;
    void ask('적던 댓글을 가져올까요?', '가져오면 입력칸에 그대로 복원해요. 등록은 직접 눌러야 해요.', '가져오기').then((yes) => {
      try {
        window.sessionStorage.removeItem(draftKey);
      } catch {
        // 저장소를 못 쓰면 초안만 남는다
      }
      if (yes) setBody(draft!);
    });
  }, [myId, draftKey]);

  const ready = comments.isSuccess;
  useEffect(() => {
    if (focus && ready) section.current?.scrollIntoView();
  }, [focus, ready]);

  const over = body.trim().length > MAX;
  const send = async () => {
    const text = body.trim();
    if (!text || over) return;
    if (!myId) {
      try {
        window.sessionStorage.setItem(draftKey, body);
      } catch {
        // 저장소를 못 쓰면 초안 복원만 빠진다
      }
      login();
      return;
    }
    try {
      await create.mutateAsync({ body: text, parentId: replyTo?.commentId });
      try {
        window.sessionStorage.removeItem(draftKey);
      } catch {
        // 저장소를 못 쓰면 초안만 남는다
      }
      // 방금 단 답글이 접힌 채로 있지 않게
      if (replyTo) setOpened((now) => [...now, replyTo.commentId]);
      setBody('');
      setReplyTo(null);
      // 새 댓글은 맨 아래에 붙는다
      if (!replyTo) setShown(Number.MAX_SAFE_INTEGER);
    } catch (error) {
      fail(error);
    }
  };
  const acts = {
    opened,
    onReplies: (c: CommentItem) => setOpened((now) => toggled(now, c.commentId)),
    onReply: open
      ? (c: CommentItem) => {
          // 적던 글은 로그인 뒤에도 남지만 누구에게 단 답글인지는 남지 않아, 답글은 로그인부터 한다
          if (!myId) return login();
          setReplyTo(c);
          input.current?.focus();
        }
      : undefined,
    // 게스트는 좋아요 개수만 본다
    onLike: open && myId ? (c: CommentItem) => like.mutate({ commentId: c.commentId, on: !c.likedByMe }, { onError: fail }) : undefined,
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
            {`댓글 ${Math.min(PAGE, items.length - shown)}개 더보기`}
          </button>
        </div>
      ) : null}
      <div className="comment-form">
        {!open ? (
          <p className="comment-note">{closedNote}</p>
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
              <textarea
                ref={input}
                rows={1}
                aria-label={replyTo ? '답글 입력' : '댓글 입력'}
                aria-invalid={over || undefined}
                aria-describedby={over ? 'comment-over' : undefined}
                placeholder={replyTo ? '답글을 입력해 주세요' : '댓글을 입력해 주세요'}
                value={body}
                onChange={(event) => setBody(event.target.value)}
              />
              <button className="primary" type="submit" disabled={!body.trim() || over || create.isPending}>
                등록하기
              </button>
            </div>
            {over ? (
              <p id="comment-over" className="comment-note" role="alert">
                {`댓글은 ${MAX.toLocaleString('ko-KR')}자까지 쓸 수 있어요. 지금 ${body.trim().length.toLocaleString('ko-KR')}자예요.`}
              </p>
            ) : null}
          </form>
        )}
      </div>
      {reporting ? <ReportDialog title="댓글 신고" target={commentTarget(reporting, 'EVENT_COMMENT')} onClose={() => setReporting(null)} /> : null}
    </section>
  );
}

type Acts = {
  opened: string[];
  onReplies: (c: CommentItem) => void;
  onReply?: (c: CommentItem) => void;
  onLike?: (c: CommentItem) => void;
  onDelete: (c: CommentItem) => void;
  onReport: (c: CommentItem) => void;
};

function Comment({ comment: c, ...acts }: Acts & { comment: CommentItem }) {
  const { opened, onReplies, onReply, onLike, onDelete, onReport } = acts;
  const repliesOpen = opened.includes(c.commentId);
  const hidden = c.blocked ? '차단한 회원의 댓글이에요' : c.deleted ? '삭제된 댓글이에요' : undefined;
  return (
    <div className="comment">
      {hidden ? (
        <p className="comment-body blocked-note">{hidden}</p>
      ) : (
        <>
          <div className="comment-head">
            <Avatar name={c.name ?? '탈'} />
            <div className="comment-main">
              <p className="comment-name">
                {c.name ?? '(탈퇴한 회원)'}
                {c.tag ? <span className="tag">{c.tag}</span> : null}
                <time dateTime={c.createdAt}>{ago(c.createdAt)}</time>
              </p>
              <p className="comment-body prose">{c.body}</p>
            </div>
          </div>
          <div className="comment-acts">
            {onLike ? (
              <button className="textbtn" type="button" aria-pressed={c.likedByMe} onClick={() => onLike(c)}>
                {c.likeCount ? `좋아요 ${c.likeCount}` : '좋아요'}
              </button>
            ) : c.likeCount ? (
              <span className="textbtn" aria-label={`좋아요 ${c.likeCount}`}>{`좋아요 ${c.likeCount}`}</span>
            ) : null}
            {c.replies.length ? (
              <button className="textbtn" type="button" aria-expanded={repliesOpen} onClick={() => onReplies(c)}>
                {repliesOpen ? '답글 접기' : `답글 ${c.replies.length}개 보기`}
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
      {repliesOpen
        ? c.replies.map((r) => <Comment key={r.commentId} comment={r} {...acts} onReply={undefined} />)
        : null}
    </div>
  );
}
