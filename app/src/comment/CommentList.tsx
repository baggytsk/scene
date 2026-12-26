import { useEffect, useRef, useState, type ReactElement } from 'react';
import { ActivityIndicator, FlatList, Pressable, View } from 'react-native';
import { Badge, Empty, Icon, Text, TextInput, confirm } from '../ui/kit';
import type { Reportable } from '../report/ReportMenu';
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

/** 신고 · 차단 시트에 넘길 것 */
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
  /** 신고 · 차단 */
  onReport: (comment: CommentItem) => void;
};

/** header: 댓글 위에 함께 스크롤되는 것 (게시판 글 본문). sent: 내가 새 댓글을 쓴 횟수, 늘면 맨 아래 새 댓글로 내려간다 */
export function CommentList({ items, empty, header, sent, refreshing, onRefresh, ...actions }: Actions & { items: CommentItem[]; empty: string; header?: ReactElement; sent: number; refreshing: boolean; onRefresh: () => void }) {
  const list = useRef<FlatList<CommentItem>>(null);
  useEffect(() => {
    if (sent === 0) return;
    // 새 줄이 그려진 다음에 내린다
    const timer = setTimeout(() => list.current?.scrollToEnd(), 100);
    return () => clearTimeout(timer);
  }, [sent]);
  return (
    <FlatList
      ref={list}
      data={items}
      keyExtractor={(c) => c.commentId}
      keyboardShouldPersistTaps="handled"
      renderItem={({ item }) => (
        <View style={{ borderBottomWidth: 1, borderBottomColor: color.line, paddingVertical: space.md, gap: space.md }}>
          <CommentRow comment={item} {...actions} />
          {item.replies.map((reply) => (
            <View key={reply.commentId} style={{ paddingLeft: space.xl }}>
              <CommentRow comment={reply} {...actions} onReply={undefined} />
            </View>
          ))}
        </View>
      )}
      ListHeaderComponent={header}
      ListEmptyComponent={<Empty>{empty}</Empty>}
      refreshing={refreshing}
      onRefresh={onRefresh}
    />
  );
}

function CommentRow({ comment, onReply, onLike, onDelete, onReport }: Actions & { comment: CommentItem }) {
  if (comment.deleted || comment.blocked) {
    return <Text style={{ color: color.sub }}>{comment.blocked ? '차단한 회원의 댓글이에요' : '삭제된 댓글이에요'}</Text>;
  }
  const remove = async () => {
    if (await confirm('댓글을 삭제할까요?', '삭제하면 되돌릴 수 없어요.', '삭제하기', 'danger')) {
      onDelete(comment);
    }
  };
  return (
    <View style={{ gap: 2 }}>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.sm }}>
        <Text style={[type.rowTitle, { flexShrink: 1 }]} numberOfLines={1}>
          {comment.name ?? '(탈퇴한 회원)'}
        </Text>
        {comment.tag ? <Badge label={comment.tag} /> : null}
        <View style={{ flex: 1 }} />
        <Action
          name={`좋아요 ${comment.likeCount}개${comment.likedByMe ? ', 누름' : ''}`}
          label={comment.likeCount ? `좋아요 ${comment.likeCount}` : '좋아요'}
          strong={comment.likedByMe}
          onPress={onLike && (() => onLike(comment))}
        />
      </View>
      <Text style={[type.note, { color: color.sub }]}>{comment.body}</Text>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.lg }}>
        <Text style={[type.tinySub, { color: color.sub }]}>{ago(comment.createdAt)}</Text>
        {onReply ? <Action label="답글" onPress={() => onReply(comment)} /> : null}
        {comment.removable ? <Action label="삭제" onPress={remove} /> : null}
        {comment.mine ? null : <Action label="더 보기" name="신고, 차단" onPress={() => onReport(comment)} />}
      </View>
    </View>
  );
}

function Action({ label, name, strong, onPress }: { label: string; name?: string; strong?: boolean; onPress?: () => void }) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={name ?? label} disabled={!onPress} onPress={onPress} hitSlop={8} style={{ minHeight: 28, justifyContent: 'center' }}>
      <Text style={[type.captionStrong, { color: strong ? color.text : color.sub }]}>{label}</Text>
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
          rows={1}
          style={{ flex: 1, minHeight: size.buttonMd, maxHeight: 120, borderRadius: radius.field, backgroundColor: color.fill, paddingHorizontal: space.lg, paddingTop: 14, paddingBottom: 14, fontSize: type.label.fontSize }}
        />
        <Pressable
          accessibilityRole="button"
          accessibilityState={{ disabled: !body.trim() || busy, busy }}
          disabled={!body.trim() || busy}
          onPress={send}
          style={{ minWidth: size.button, height: size.buttonMd, borderRadius: radius.field, alignItems: 'center', justifyContent: 'center', backgroundColor: body.trim() ? color.primary : color.fillStrong }}
        >
          {busy ? <ActivityIndicator color={color.onPrimary} /> : <Text style={[type.labelStrong, { color: body.trim() ? color.onPrimary : color.sub }]}>전송</Text>}
        </Pressable>
      </View>
    </View>
  );
}
