import { router } from 'expo-router';
import { Pressable, StyleSheet, View } from 'react-native';
import { isWeb } from '../auth/tokens';
import { ago } from '../reservation/seoul';
import { Badge, Icon, Text, useStacked } from '../ui/kit';
import { color, radius, space, type } from '../ui/tokens';
import type { PostSummary } from './api';
import { authorName, postSub } from './labels';

const kindOf = (p: PostSummary) => (p.kind === 'NOTICE' ? '공지' : (p.category?.name ?? '일반'));
const open = (clubId: string, p: PostSummary) => () => router.push(`/clubs/${clubId}/board/${p.postId}`);

/** 게시판의 글 한 줄: 제목, 본문 한 줄, 작성자와 때와 카테고리, 좋아요와 댓글 수. 공지는 제목 위에 적는다 */
export function PostRow({ clubId, post: p }: { clubId: string; post: PostSummary }) {
  return (
    <Pressable accessibilityRole="button" onPress={open(clubId, p)} style={({ pressed }) => [styles.row, pressed && { opacity: 0.7 }]}>
      {p.pinned || p.kind === 'NOTICE' ? <Text style={type.tiny}>{p.pinned ? '고정 공지' : '공지'}</Text> : null}
      <Text style={type.rowTitle} numberOfLines={2}>
        {p.title}
      </Text>
      {p.bodyPreview ? (
        <Text style={[type.rowSub, { color: color.subStrong }]} numberOfLines={1}>
          {p.bodyPreview}
        </Text>
      ) : null}
      <View style={{ flexDirection: 'row', alignItems: 'center', flexWrap: 'wrap', gap: space.md, paddingTop: 2 }}>
        <Text style={[type.tinySub, { color: color.sub, flexGrow: 1, flexShrink: 1 }]}>{[authorName(p.author), ago(p.createdAt), p.category?.name].filter(Boolean).join(', ')}</Text>
        <Count icon="heart" name="좋아요" n={p.likeCount} />
        <Count icon="comment" name="댓글" n={p.commentCount} />
      </View>
    </Pressable>
  );
}

/** 0이면 적지 않는다 */
function Count({ icon, name, n }: { icon: 'heart' | 'comment'; name: string; n: number }) {
  if (!n) return null;
  return (
    <View accessible accessibilityLabel={`${name} ${n}개`} style={{ flexDirection: 'row', alignItems: 'center', gap: space.xs }}>
      <Icon name={icon} size={14} color={color.subStrong} />
      <Text style={[type.tiny, { color: color.subStrong }]}>{String(n)}</Text>
    </View>
  );
}

/** 웹 게시판 표의 머리줄: 분류, 제목, 작성자, 시간, 좋아요, 댓글 */
export function PostTableHead() {
  return (
    <View style={[styles.tableRow, styles.tableHead]}>
      <Text style={[styles.cell, styles.kindCell, styles.headText]}>분류</Text>
      <Text style={[styles.cell, styles.titleCell, styles.headText]}>제목</Text>
      <Text style={[styles.cell, styles.authorCell, styles.headText]}>작성자</Text>
      <Text style={[styles.cell, styles.timeCell, styles.headText]}>시간</Text>
      <Text style={[styles.cell, styles.countCell, styles.headText]}>좋아요</Text>
      <Text style={[styles.cell, styles.countCell, styles.headText]}>댓글</Text>
    </View>
  );
}

/** 웹 게시판 표의 글 한 줄 */
export function PostTableRow({ clubId, post: p }: { clubId: string; post: PostSummary }) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={`${kindOf(p)}, ${p.title}, ${authorName(p.author)}, 좋아요 ${p.likeCount}개, 댓글 ${p.commentCount}개`}
      onPress={open(clubId, p)}
      style={({ pressed }) => [styles.tableRow, pressed && { opacity: 0.7 }]}
    >
      <Text style={[styles.cell, styles.kindCell, { color: color.sub }]} numberOfLines={1}>
        {kindOf(p)}
      </Text>
      <Text style={[styles.cell, styles.titleCell, type.bodyStrong]} numberOfLines={1}>
        {p.title}
      </Text>
      <Text style={[styles.cell, styles.authorCell, { color: color.sub }]} numberOfLines={1}>
        {authorName(p.author)}
      </Text>
      <Text style={[styles.cell, styles.timeCell, { color: color.sub }]} numberOfLines={1}>
        {ago(p.createdAt)}
      </Text>
      <Text style={[styles.cell, styles.countCell, { color: color.subStrong }]}>{String(p.likeCount)}</Text>
      <Text style={[styles.cell, styles.countCell, { color: color.subStrong }]}>{String(p.commentCount)}</Text>
    </Pressable>
  );
}

/** 맨 위의 고정 공지. 앱은 다른 글과 같은 줄, 웹은 상자 */
export function PinnedPost({ clubId, post: p }: { clubId: string; post: PostSummary }) {
  const stacked = useStacked();
  if (!isWeb) return <PostRow clubId={clubId} post={p} />;
  return (
    <Pressable accessibilityRole="button" onPress={open(clubId, p)} style={({ pressed }) => [styles.pinned, pressed && { opacity: 0.7 }]}>
      <Icon name="pin" size={18} color={color.subStrong} />
      <View style={{ flex: 1, gap: 2 }}>
        <Text style={type.bodyStrong} numberOfLines={stacked ? 4 : 2}>
          {p.title}
        </Text>
        <Text style={[type.rowSub, { color: color.sub }]}>{postSub(p)}</Text>
      </View>
      {stacked ? null : (
        <View>
          <Badge label="공지" tone="soft" small />
        </View>
      )}
    </Pressable>
  );
}

/** 동아리 홈의 짧은 줄: 제목, 작성자와 때. 웹은 카테고리도 */
export function PostLine({ clubId, post: p }: { clubId: string; post: PostSummary }) {
  return (
    <Pressable accessibilityRole="button" onPress={open(clubId, p)} style={({ pressed }) => [styles.row, isWeb ? { gap: space.xs } : { gap: 2, paddingVertical: 9, borderBottomWidth: 0 }, pressed && { opacity: 0.7 }]}>
      {isWeb ? <Text style={[type.tiny, { color: color.sub }]}>{kindOf(p)}</Text> : null}
      <Text style={isWeb ? type.bodyStrong : type.rowTitle} numberOfLines={1}>
        {p.title}
      </Text>
      <Text style={[isWeb ? type.tinySub : type.rowSub, { color: color.sub }]}>{p.pinned ? '고정 공지' : [authorName(p.author), ago(p.createdAt)].filter(Boolean).join(', ')}</Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  row: { gap: 3, paddingVertical: isWeb ? space.md : 14, borderBottomWidth: 1, borderBottomColor: isWeb ? color.line : color.lineStrong },
  pinned: { flexDirection: 'row', alignItems: 'flex-start', gap: space.md, borderRadius: radius.lg, backgroundColor: color.surface, paddingHorizontal: space.lg, paddingVertical: 14, marginBottom: space.sm },
  tableRow: { flexDirection: 'row', alignItems: 'center', gap: space.sm, minHeight: 52, paddingVertical: space.sm, borderBottomWidth: 1, borderBottomColor: color.line },
  tableHead: { minHeight: 40, borderBottomColor: color.lineStrong },
  cell: { ...type.caption, flexShrink: 1 },
  headText: { ...type.captionStrong, color: color.sub },
  kindCell: { width: 48 },
  titleCell: { flex: 1, minWidth: 0 },
  authorCell: { width: 72 },
  timeCell: { width: 64 },
  countCell: { width: 40, textAlign: 'right' },
});
