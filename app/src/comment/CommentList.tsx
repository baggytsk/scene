import { useState } from 'react';
import { FlatList, Pressable, View } from 'react-native';
import { Badge, Button, Empty, Icon, Text, TextInput, confirm, shortDate } from '../ui/kit';
import { color, radius, size, space, type } from '../ui/tokens';

/** 댓글 하나 (행사 · 게시판이 함께 쓴다). 답글은 한 단계 */
export type CommentItem = {
  commentId: string;
  body?: string;
  /** 비어 있으면 탈퇴한 사람 */
  name?: string;
  mine: boolean;
  /** 이름 옆 표시 ('주최') */
  tag?: string;
  createdAt: string;
  deleted: boolean;
  likeCount: number;
  likedByMe: boolean;
  replies: CommentItem[];
};

type Actions = {
  /** 없으면 쓸 수 없는 곳 (취소된 행사) */
  onReply?: (parent: CommentItem) => void;
  onLike?: (comment: CommentItem) => void;
  onDelete: (comment: CommentItem) => void;
};

export function CommentList({ items, empty, refreshing, onRefresh, ...actions }: Actions & { items: CommentItem[]; empty: string; refreshing: boolean; onRefresh: () => void }) {
  return (
    <FlatList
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
      ListEmptyComponent={<Empty>{empty}</Empty>}
      refreshing={refreshing}
      onRefresh={onRefresh}
    />
  );
}

function CommentRow({ comment, onReply, onLike, onDelete }: Actions & { comment: CommentItem }) {
  if (comment.deleted) {
    return <Text style={{ color: color.sub }}>삭제된 댓글이에요</Text>;
  }
  const remove = async () => {
    if (await confirm('댓글을 지울까요?', '지우면 되돌릴 수 없어요.', '지우기')) {
      onDelete(comment);
    }
  };
  return (
    <View style={{ gap: space.xs }}>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.sm }}>
        <Text style={type.labelStrong}>{comment.name ?? '(탈퇴한 회원)'}</Text>
        {comment.tag ? <Badge label={comment.tag} /> : null}
        <Text style={[type.caption, { color: color.sub }]}>{shortDate(comment.createdAt, true)}</Text>
      </View>
      <Text>{comment.body}</Text>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.lg }}>
        <Action
          name={`좋아요 ${comment.likeCount}개${comment.likedByMe ? ', 누름' : ''}`}
          label={`${comment.likedByMe ? '좋아요 취소' : '좋아요'}${comment.likeCount ? ` ${comment.likeCount}` : ''}`}
          strong={comment.likedByMe}
          onPress={onLike && (() => onLike(comment))}
        />
        {onReply ? <Action label="답글" onPress={() => onReply(comment)} /> : null}
        {comment.mine ? <Action label="지우기" onPress={remove} /> : null}
      </View>
    </View>
  );
}

function Action({ label, name, strong, onPress }: { label: string; name?: string; strong?: boolean; onPress?: () => void }) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={name ?? label} disabled={!onPress} onPress={onPress} hitSlop={8} style={{ minHeight: 28, justifyContent: 'center' }}>
      <Text style={[strong ? type.labelStrong : type.label, { color: strong ? color.text : color.sub }]}>{label}</Text>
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
          placeholder={replyTo ? '답글을 적어 주세요' : '댓글을 적어 주세요'}
          value={body}
          onChangeText={setBody}
          maxLength={MAX}
          multiline
          style={{ flex: 1, minHeight: size.button, maxHeight: 120, borderRadius: radius.lg, backgroundColor: color.fill, paddingHorizontal: space.lg, paddingTop: space.lg, paddingBottom: space.lg }}
        />
        <Button label="등록" onPress={send} busy={busy} disabled={!body.trim()} />
      </View>
    </View>
  );
}
