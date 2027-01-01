import { useEffect, useRef, useState, type ReactElement } from 'react';
import { isWeb } from '../auth/tokens';
import { ActivityIndicator, FlatList, Pressable, View } from 'react-native';
import { Avatar, Icon, Sheet, SheetMenuRow, Text, TextInput, afterSheet, confirm } from '../ui/kit';
import { ReportRows, type Reportable } from '../report/ReportMenu';
import { ago } from '../reservation/seoul';
import { color, radius, size, space, type } from '../ui/tokens';

/** 댓글 하나 (행사 · 게시판이 함께 쓴다). 답글은 한 단계 */
export type CommentItem = {
  commentId: string;
  body?: string;
  /** 비어 있으면 탈퇴한 회원 */
  name?: string;
  authorId?: string;
  /** 내가 쓴 것 (신고 · 차단할 수 없음) */
  mine: boolean;
  /** 지울 수 있음 (내 댓글 · 게시판은 공지 작성 권한자도) */
  removable: boolean;
  /** 이름 옆 표시 ('주최') */
  tag?: string;
  createdAt: string;
  deleted: boolean;
  /** 내가 차단한 회원의 댓글. 남의 답글이 달려 있어 자리만 남음 */
  blocked: boolean;
  likeCount: number;
  likedByMe: boolean;
  replies: CommentItem[];
};

/** 신고 · 차단에 넘길 것 */
export const commentTarget = (c: CommentItem, type: 'POST_COMMENT' | 'EVENT_COMMENT'): Reportable => ({
  type,
  id: c.commentId,
  author: c.authorId ? { userId: c.authorId, name: c.name } : undefined,
});

type Actions = {
  /** 없으면 쓸 수 없는 곳 (취소된 행사) */
  onReply?: (parent: CommentItem) => void;
  onLike?: (comment: CommentItem) => void;
  onDelete: (comment: CommentItem) => void;
  /** 신고 · 차단할 때의 종류 */
  kind: 'POST_COMMENT' | 'EVENT_COMMENT';
  /** 로그인 전이면 신고 대신 부른다 */
  onLogin?: () => void;
};

/** 방금 내가 쓴 댓글. 쓸 때마다 새로 만든다. parentId: 답글이면 그 댓글 */
export type Sent = { parentId?: string };

/** header: 댓글 위에 함께 스크롤되는 것 (게시판 글 본문). sent: 방금 내가 쓴 것. 새 댓글이면 맨 아래로, 답글이면(parentId) 그 묶음의 끝으로 간다 */
export function CommentList({ items, empty, header, sent, refreshing, onRefresh, onReply, ...actions }: Actions & { items: CommentItem[]; empty: ReactElement; header?: ReactElement; sent?: Sent; refreshing: boolean; onRefresh: () => void }) {
  const list = useRef<FlatList<CommentItem>>(null);
  /** 답글을 펼친 댓글 */
  const [opened, setOpened] = useState<string[]>([]);
  const [menu, setMenu] = useState<CommentItem>();
  const latest = useRef(items);
  useEffect(() => {
    latest.current = items;
  });
  useEffect(() => {
    if (!sent) return;
    const { parentId } = sent;
    // 새 줄이 그려진 다음에 옮긴다. 쓰는 사이에 접었으면 다시 펼친다
    const open = setTimeout(() => parentId && setOpened((ids) => [...new Set([...ids, parentId])]), 0);
    const move = setTimeout(() => {
      const index = parentId ? latest.current.findIndex((c) => c.commentId === parentId) : -1;
      if (index >= 0) list.current?.scrollToIndex({ index, viewPosition: 1 });
      else if (!parentId) list.current?.scrollToEnd();
    }, 150);
    return () => {
      clearTimeout(open);
      clearTimeout(move);
    };
  }, [sent]);
  // 답글을 쓰면 그 자리에서 보이게 펼쳐 둔다
  const reply = onReply && ((c: CommentItem) => {
    setOpened((ids) => [...new Set([...ids, c.commentId])]);
    onReply(c);
  });
  const isParent = (c: CommentItem) => items.some((i) => i.commentId === c.commentId);
  return (
    <>
      <FlatList
        ref={list}
        data={items}
        keyExtractor={(c) => c.commentId}
        keyboardShouldPersistTaps="handled"
        extraData={opened}
        // 아직 그리지 않은 먼 줄이면 어림한 자리로 먼저 간다
        onScrollToIndexFailed={({ index, averageItemLength }) => {
          list.current?.scrollToOffset({ offset: averageItemLength * index });
          setTimeout(() => list.current?.scrollToIndex({ index, viewPosition: 1 }), 200);
        }}
        renderItem={({ item }) => {
          const open = opened.includes(item.commentId);
          const toggle = () => setOpened((ids) => (open ? ids.filter((id) => id !== item.commentId) : [...ids, item.commentId]));
          return (
            <View style={{ paddingVertical: space.sm, gap: space.md }}>
              <CommentRow comment={item} onReply={reply} onLike={actions.onLike} onMenu={setMenu} open={open} onToggle={toggle} />
              {open ? (
                <View style={{ paddingLeft: AVATAR + GAP, gap: space.md }}>
                  {item.replies.map((r) => (
                    <CommentRow key={r.commentId} small comment={r} onLike={actions.onLike} onMenu={setMenu} />
                  ))}
                </View>
              ) : null}
            </View>
          );
        }}
        ListHeaderComponent={header}
        ListEmptyComponent={empty}
        contentContainerStyle={{ flexGrow: 1, paddingBottom: space.lg }}
        refreshing={refreshing}
        onRefresh={onRefresh}
      />
      {menu ? <CommentMenu comment={menu} {...actions} onReply={isParent(menu) ? reply : undefined} onClose={() => setMenu(undefined)} /> : null}
    </>
  );
}

const AVATAR = 32;
const AVATAR_SMALL = 26;
const GAP = 10;

type RowProps = Pick<Actions, 'onReply' | 'onLike'> & { comment: CommentItem; /** 답글 */ small?: boolean; onMenu: (comment: CommentItem) => void; open?: boolean; onToggle?: () => void };

function CommentRow({ comment: c, small, open, onReply, onLike, onMenu, onToggle }: RowProps) {
  const d = small ? AVATAR_SMALL : AVATAR;
  const replies = c.replies.length && onToggle ? <Action label={open ? `답글 ${c.replies.length}개 접기` : `답글 ${c.replies.length}개 보기`} onPress={onToggle} /> : null;
  if (c.deleted || c.blocked) {
    return (
      <View style={{ flexDirection: 'row', gap: GAP }}>
        <View aria-hidden style={{ width: d, height: d, borderRadius: radius.pill, backgroundColor: color.fill }} />
        <View style={{ flex: 1, justifyContent: 'center', minHeight: d }}>
          <Text style={[type.rowSub, { color: color.sub }]}>{c.blocked ? '차단한 회원의 댓글이에요' : '삭제된 댓글이에요'}</Text>
          {replies}
        </View>
      </View>
    );
  }
  const name = c.name ?? '(탈퇴한 회원)';
  return (
    <View style={{ flexDirection: 'row', gap: GAP }}>
      <Avatar name={name} size={d} />
      <Pressable accessible={false} onLongPress={() => onMenu(c)} style={({ pressed }) => [{ flex: 1, gap: 2 }, pressed && { opacity: 0.7 }]}>
        <View style={{ flexDirection: 'row', alignItems: 'center', gap: 6 }}>
          <Text style={[type.captionStrong, { flexShrink: 1 }]} numberOfLines={1}>
            {name}
          </Text>
          {/* 역할 이름은 스무 자까지라, 이름과 시간을 밀어내지 않게 */}
          {c.tag ? (
            <Text style={[type.tiny, { maxWidth: 96, color: color.subStrong }]} numberOfLines={1}>
              {c.tag}
            </Text>
          ) : null}
          <Text style={[type.tinySub, { color: color.sub }]}>{ago(c.createdAt)}</Text>
        </View>
        <Text style={type.prose}>{c.body}</Text>
        <View style={{ flexDirection: 'row', alignItems: 'center', flexWrap: 'wrap', columnGap: space.md }}>
          {onReply ? <Action label="답글 달기" onPress={() => onReply(c)} /> : null}
          {replies}
          <Action label="더 보기" name={`${name} 댓글 더 보기`} onPress={() => onMenu(c)} />
        </View>
      </Pressable>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel={`좋아요 ${c.likeCount}개${c.likedByMe ? ', 누름' : ''}`}
        accessibilityState={{ disabled: !onLike }}
        disabled={!onLike}
        onPress={onLike && (() => onLike(c))}
        hitSlop={4}
        style={{ width: 40, minHeight: size.touch, alignItems: 'center', paddingTop: 2, marginRight: -10, gap: 1 }}
      >
        <Icon name={c.likedByMe ? 'heartOn' : 'heart'} size={16} color={c.likedByMe ? color.like : color.sub} />
        {c.likeCount ? <Text style={[type.micro, { color: color.subStrong }]}>{String(c.likeCount)}</Text> : null}
      </Pressable>
    </View>
  );
}

/** 댓글 하나의 할 일: 답글 · 삭제 · 신고 · 차단. 길게 누르거나 '더 보기'로 연다 */
function CommentMenu({ comment: c, kind, onReply, onDelete, onLogin, onClose }: Actions & { comment: CommentItem; onClose: () => void }) {
  const remove = async () => {
    if (await confirm('댓글을 삭제할까요?', '삭제하면 되돌릴 수 없어요.', '삭제하기', 'danger')) {
      onClose();
      onDelete(c);
    }
  };
  const then = (run: () => void) => () => {
    onClose();
    afterSheet(run);
  };
  return (
    <Sheet title="댓글" onClose={onClose}>
      <View style={{ borderRadius: radius.md, backgroundColor: color.fill, paddingHorizontal: 14, paddingVertical: space.md, gap: 2 }}>
        <Text style={type.captionStrong}>{c.name ?? '(탈퇴한 회원)'}</Text>
        <Text style={type.rowSub} numberOfLines={2}>
          {c.body}
        </Text>
      </View>
      <View>
        {onReply ? <SheetMenuRow label="답글 달기" onPress={then(() => onReply(c))} /> : null}
        {c.mine ? null : onLogin ? <SheetMenuRow label="댓글 신고하기" onPress={then(onLogin)} /> : <ReportRows target={commentTarget(c, kind)} onClose={onClose} />}
        {c.removable ? <SheetMenuRow danger label="삭제하기" onPress={() => void remove()} /> : null}
        <SheetMenuRow last label="닫기" onPress={onClose} />
      </View>
    </Sheet>
  );
}

function Action({ label, name, onPress }: { label: string; name?: string; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={name ?? label} onPress={onPress} hitSlop={6} style={{ minHeight: 32, justifyContent: 'center' }}>
      <Text style={[type.tiny, { color: color.sub }]}>{label}</Text>
    </Pressable>
  );
}

const MAX = 1000;

/** 화면 아래 입력 칸. 실패하면 쓴 글을 남긴다 */
export function CommentInput({ replyTo, onCancelReply, onSend }: { replyTo: CommentItem | null; onCancelReply: () => void; onSend: (body: string) => Promise<boolean> }) {
  const [body, setBody] = useState('');
  const [busy, setBusy] = useState(false);
  const send = async () => {
    setBusy(true);
    if (await onSend(body.trim())) {
      setBody('');
    }
    setBusy(false);
  };
  return (
    <View style={{ gap: space.sm }}>
      {replyTo ? (
        <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' }}>
          <Text style={[type.label, { color: color.sub }]}>{`${replyTo.name ?? '(탈퇴한 회원)'}님에게 답글`}</Text>
          <Pressable accessibilityRole="button" accessibilityLabel="답글 그만두기" onPress={onCancelReply} hitSlop={12}>
            <Icon name="close" size={size.iconSm} color={color.sub} />
          </Pressable>
        </View>
      ) : null}
      <View style={{ flexDirection: 'row', alignItems: 'flex-end', gap: space.sm }}>
        <TextInput
          accessibilityLabel="댓글"
          placeholder={replyTo ? '답글 입력' : '댓글 입력'}
          value={body}
          onChangeText={setBody}
          maxLength={MAX}
          multiline
          rows={isWeb ? 1 : undefined}
          style={{ flex: 1, minHeight: size.buttonBar, maxHeight: 120, borderRadius: size.buttonBar / 2, ...(isWeb ? { backgroundColor: color.bg, borderWidth: 1, borderColor: color.control } : { backgroundColor: color.fill }), paddingHorizontal: space.lg, paddingTop: 16, paddingBottom: 16, fontSize: type.label.fontSize }}
        />
        <Pressable
          accessibilityRole="button"
          accessibilityLabel={replyTo ? '답글 보내기' : '댓글 보내기'}
          accessibilityState={{ disabled: !body.trim() || busy, busy }}
          disabled={!body.trim() || busy}
          onPress={send}
          style={{ width: size.buttonBar, height: size.buttonBar, borderRadius: size.buttonBar / 2, alignItems: 'center', justifyContent: 'center', backgroundColor: body.trim() ? color.primary : color.fillStrong }}
        >
          {busy ? <ActivityIndicator color={color.onPrimary} /> : <Icon name="send" size={18} color={body.trim() ? color.onPrimary : color.sub} />}
        </Pressable>
      </View>
    </View>
  );
}
