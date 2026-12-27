import { router } from 'expo-router';
import { Pressable, StyleSheet, View } from 'react-native';
import { ago } from '../reservation/seoul';
import { Badge, Icon, Text, useStacked } from '../ui/kit';
import { color, radius, space, type } from '../ui/tokens';
import type { PostSummary } from './api';
import { authorName, postSub } from './labels';

const kindOf = (p: PostSummary) => (p.kind === 'NOTICE' ? '공지' : (p.category?.name ?? '일반'));
const open = (clubId: string, p: PostSummary) => () => router.push(`/clubs/${clubId}/board/${p.postId}`);

/** 게시판의 글 한 줄: 카테고리, 제목, 본문 한 줄, 작성자와 때, 좋아요와 댓글 수 */
export function PostRow({ clubId, post: p }: { clubId: string; post: PostSummary }) {
  return (
    <Pressable accessibilityRole="button" onPress={open(clubId, p)} style={({ pressed }) => [styles.row, pressed && { opacity: 0.7 }]}>
      <Text style={[type.tiny, { color: color.sub }]}>{kindOf(p)}</Text>
      <Text style={type.rowTitle} numberOfLines={2}>
        {p.title}
      </Text>
      {p.bodyPreview ? (
        <Text style={[type.rowSub, { color: color.subStrong }]} numberOfLines={1}>
          {p.bodyPreview}
        </Text>
      ) : null}
      <View style={{ flexDirection: 'row', alignItems: 'center', flexWrap: 'wrap', gap: space.md, paddingTop: 2 }}>
        <Text style={[type.tinySub, { color: color.sub, flexGrow: 1, flexShrink: 1 }]}>{[authorName(p.author), ago(p.createdAt), p.pinned ? '고정' : undefined].filter(Boolean).join(', ')}</Text>
        <Count icon="heart" name="좋아요" n={p.likeCount} />
        <Count icon="comment" name="댓글" n={p.commentCount} />
      </View>
    </Pressable>
  );
}

function Count({ icon, name, n }: { icon: 'heart' | 'comment'; name: string; n: number }) {
  return (
    <View accessible accessibilityLabel={`${name} ${n}개`} style={{ flexDirection: 'row', alignItems: 'center', gap: space.xs }}>
      <Icon name={icon} size={14} color={color.subStrong} />
      <Text style={[type.tiny, { color: color.subStrong }]}>{String(n)}</Text>
    </View>
  );
}

/** 맨 위의 고정 공지 */
export function PinnedPost({ clubId, post: p }: { clubId: string; post: PostSummary }) {
  const stacked = useStacked();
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

/** 동아리 홈의 짧은 줄: 카테고리, 제목, 작성자와 때 */
export function PostLine({ clubId, post: p }: { clubId: string; post: PostSummary }) {
  return (
    <Pressable accessibilityRole="button" onPress={open(clubId, p)} style={({ pressed }) => [styles.row, { gap: space.xs }, pressed && { opacity: 0.7 }]}>
      <Text style={[type.tiny, { color: color.sub }]}>{kindOf(p)}</Text>
      <Text style={type.bodyStrong} numberOfLines={1}>
        {p.title}
      </Text>
      <Text style={[type.tinySub, { color: color.sub }]}>{p.pinned ? '고정 공지' : [authorName(p.author), ago(p.createdAt)].filter(Boolean).join(', ')}</Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  row: { gap: 3, paddingVertical: space.md, borderBottomWidth: 1, borderBottomColor: color.line },
  pinned: { flexDirection: 'row', alignItems: 'flex-start', gap: space.md, borderRadius: radius.lg, backgroundColor: color.surface, paddingHorizontal: space.lg, paddingVertical: 14, marginBottom: space.sm },
});
