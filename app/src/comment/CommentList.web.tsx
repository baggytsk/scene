import { useEffect, useRef, useState, type FormEvent, type ReactElement } from 'react';
import { ago } from '../reservation/seoul';
import { ask, Dialog } from '../web/dialog';
import { Icon } from '../web/Icon';
import { Avatar } from '../web/parts';
import { ReportDialog } from '../web/ReportDialog';
import type { CommentItem, Sent } from './CommentList';

export type { CommentItem, Sent };

type Actions = {
  onReply?: (parent: CommentItem) => void;
  onLike?: (comment: CommentItem) => void;
  onDelete: (comment: CommentItem) => void;
  kind: 'POST_COMMENT' | 'EVENT_COMMENT';
  onLogin?: () => void;
};

const targetOf = (c: CommentItem, type: Actions['kind']) => ({
  type,
  id: c.commentId,
  author: c.authorId ? { userId: c.authorId, name: c.name } : undefined,
});

/** 웹 댓글 목록 (게시판). 답글은 한 단계, 신고와 차단은 모달로 연다. 내 댓글에는 신고와 차단을 숨긴다 */
export function CommentList({ items, empty, header, sent, onReply, ...actions }: Actions & { items: CommentItem[]; empty: ReactElement; header?: ReactElement; sent?: Sent; refreshing: boolean; onRefresh: () => void }) {
  const [opened, setOpened] = useState<string[]>([]);
  const [menu, setMenu] = useState<CommentItem>();
  const end = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!sent) return;
    if (sent.parentId) setOpened((ids) => [...new Set([...ids, sent.parentId!])]);
    const move = setTimeout(() => end.current?.scrollIntoView({ block: 'end' }), 150);
    return () => clearTimeout(move);
  }, [sent]);
  const reply =
    onReply &&
    ((c: CommentItem) => {
      setOpened((ids) => [...new Set([...ids, c.commentId])]);
      onReply(c);
    });
  const isParent = (c: CommentItem) => items.some((i) => i.commentId === c.commentId);
  return (
    <div className="sw">
      {header}
      {items.length ? (
        items.map((item) => {
          const open = opened.includes(item.commentId);
          return (
            <div key={item.commentId}>
              <CommentRow
                comment={item}
                onReply={reply}
                onLike={actions.onLike}
                onMenu={setMenu}
                open={open}
                onToggle={() => setOpened((ids) => (open ? ids.filter((id) => id !== item.commentId) : [...ids, item.commentId]))}
              />
              {open
                ? item.replies.map((r) => <CommentRow key={r.commentId} reply comment={r} onLike={actions.onLike} onMenu={setMenu} />)
                : null}
            </div>
          );
        })
      ) : (
        empty
      )}
      <div ref={end} />
      {menu ? (
        <CommentMenu comment={menu} {...actions} onReply={isParent(menu) ? reply : undefined} onClose={() => setMenu(undefined)} />
      ) : null}
    </div>
  );
}

function CommentRow({
  comment: c,
  reply,
  open,
  onReply,
  onLike,
  onMenu,
  onToggle,
}: {
  comment: CommentItem;
  reply?: boolean;
  open?: boolean;
  onReply?: (c: CommentItem) => void;
  onLike?: (c: CommentItem) => void;
  onMenu: (c: CommentItem) => void;
  onToggle?: () => void;
}) {
  const replies =
    c.replies.length && onToggle ? (
      <button className="textbtn" type="button" aria-expanded={open} onClick={onToggle}>
        {open ? `답글 ${c.replies.length}개 접기` : `답글 ${c.replies.length}개 보기`}
      </button>
    ) : null;
  if (c.deleted || c.blocked) {
    return (
      <div className="comment" style={reply ? { marginLeft: 24 } : undefined}>
        <p className="comment-body blocked-note">{c.blocked ? '차단한 회원의 댓글이에요' : '삭제된 댓글이에요'}</p>
        {replies ? <div className="comment-acts">{replies}</div> : null}
      </div>
    );
  }
  const name = c.name ?? '(탈퇴한 회원)';
  return (
    <div className="comment" style={reply ? { marginLeft: 24 } : undefined}>
      <div className="comment-head">
        <Avatar name={name} />
        <div className="comment-main">
          <p className="comment-name">
            {name}
            {c.tag ? <span className="tag">{c.tag}</span> : null}
            <time dateTime={c.createdAt}>{ago(c.createdAt)}</time>
          </p>
          <p className="comment-body prose">{c.body}</p>
          <div className="comment-acts">
            {onLike ? (
              <button className="textbtn" type="button" aria-pressed={c.likedByMe} aria-label={`좋아요 ${c.likeCount}개`} onClick={() => onLike(c)}>
                <Icon name="heart" size={16} filled={c.likedByMe} />
                {c.likeCount ? `좋아요 ${c.likeCount}` : '좋아요'}
              </button>
            ) : c.likeCount ? (
              <span className="textbtn">{`좋아요 ${c.likeCount}`}</span>
            ) : null}
            {onReply ? (
              <button className="textbtn" type="button" onClick={() => onReply(c)}>답글 달기</button>
            ) : null}
            {replies}
            <button className="textbtn" type="button" aria-label={`${name} 댓글 더 보기`} onClick={() => onMenu(c)}>더 보기</button>
          </div>
        </div>
      </div>
    </div>
  );
}

/** 댓글 하나의 할 일: 답글, 삭제, 신고, 차단 */
function CommentMenu({ comment: c, kind, onReply, onDelete, onLogin, onClose }: Actions & { comment: CommentItem; onClose: () => void }) {
  const [reporting, setReporting] = useState(false);
  const remove = async () => {
    if (await ask('댓글을 삭제할까요?', '삭제하면 되돌릴 수 없어요.', '삭제하기', 'danger')) {
      onClose();
      onDelete(c);
    }
  };
  if (reporting) return <ReportDialog title="댓글 신고" target={targetOf(c, kind)} onClose={onClose} />;
  return (
    <Dialog title="댓글" message={c.body} onClose={onClose}>
      <div className="comment-menu" role="menu" aria-label="댓글 메뉴" style={{ flex: '1 1 100%' }}>
        {onReply ? (
          <button className="menu-row" type="button" role="menuitem" onClick={() => { onClose(); onReply(c); }}>
            <span className="menu-main"><b>답글 달기</b></span>
          </button>
        ) : null}
        {c.mine ? null : (
          <button
            className="menu-row"
            type="button"
            role="menuitem"
            onClick={() => (onLogin ? (onClose(), onLogin()) : setReporting(true))}
          >
            <span className="menu-main"><b>댓글 신고하기</b></span>
          </button>
        )}
        {c.removable ? (
          <button className="menu-row danger" type="button" role="menuitem" onClick={() => void remove()}>
            <span className="menu-main"><b>삭제하기</b></span>
          </button>
        ) : null}
        <button className="menu-row" type="button" role="menuitem" onClick={onClose}>
          <span className="menu-main"><b>닫기</b></span>
        </button>
      </div>
    </Dialog>
  );
}

const MAX = 1000;

/** 웹 댓글 입력 칸. 실패하면 쓴 글을 남긴다 */
export function CommentInput({ replyTo, onCancelReply, onSend }: { replyTo: CommentItem | null; onCancelReply: () => void; onSend: (body: string) => Promise<boolean> }) {
  const [body, setBody] = useState('');
  const [busy, setBusy] = useState(false);
  const over = body.trim().length > MAX;
  const send = async (e: FormEvent) => {
    e.preventDefault();
    if (!body.trim() || over || busy) return;
    setBusy(true);
    if (await onSend(body.trim())) setBody('');
    setBusy(false);
  };
  return (
    <form className="sw comment-form" onSubmit={(e) => void send(e)}>
      {replyTo ? (
        <p className="comment-note">
          {`${replyTo.name ?? '(탈퇴한 회원)'}님에게 답글`}
          <button className="textbtn" type="button" aria-label="답글 그만두기" onClick={onCancelReply}>답글 그만두기</button>
        </p>
      ) : null}
      <div className="comment-input">
        <textarea
          rows={1}
          aria-label="댓글"
          aria-invalid={over || undefined}
          placeholder={replyTo ? '답글 입력' : '댓글 입력'}
          value={body}
          onChange={(e) => setBody(e.target.value)}
        />
        <button className="primary" type="submit" disabled={!body.trim() || over || busy}>등록</button>
      </div>
      {over ? <p className="err" role="alert">{`댓글은 ${MAX.toLocaleString('ko-KR')}자까지 쓸 수 있어요.`}</p> : null}
    </form>
  );
}
