import type { ReactNode } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';
import { Icon, Text, useStacked } from '../ui/kit';
import { color, radius, size, space, type } from '../ui/tokens';

/** 오늘 카드 (홈 · 동아리 홈). 누를 수 있으면 끝에 ›, action은 › 대신 놓는 버튼 */
export function PlanCard({ title, badge, lines = [], action, onPress }: { title: string; badge?: ReactNode; lines?: string[]; action?: ReactNode; onPress?: () => void }) {
  const under = useStacked();
  return (
    <Pressable accessibilityRole={onPress ? 'button' : undefined} disabled={!onPress} onPress={onPress} style={({ pressed }) => [styles.card, pressed && { opacity: 0.7 }]}>
      <View style={styles.clock}>
        <Icon name="clock" size={26} color={color.subStrong} />
      </View>
      <View style={{ flex: 1 }}>
        <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.sm, flexWrap: under ? 'wrap' : 'nowrap' }}>
          <Text style={[type.rowTitle, { flexShrink: 1 }]} numberOfLines={under ? 2 : 1}>
            {title}
          </Text>
          {badge}
        </View>
        {lines.map((line) => (
          <Text key={line} style={[type.rowSub, { color: color.sub }]} numberOfLines={under ? 2 : 1}>
            {line}
          </Text>
        ))}
        {under && action ? <View style={{ alignItems: 'flex-start', paddingTop: space.sm }}>{action}</View> : null}
      </View>
      {action ? (under ? null : action) : onPress ? <Icon name="next" size={size.iconSm} /> : null}
    </Pressable>
  );
}

const styles = StyleSheet.create({
  card: { flexDirection: 'row', alignItems: 'center', gap: 14, minHeight: 94, borderRadius: radius.sheet, backgroundColor: color.surface, paddingHorizontal: space.xl, paddingVertical: space.lg },
  clock: { width: 54, height: 54, borderRadius: radius.pill, backgroundColor: color.fill, alignItems: 'center', justifyContent: 'center' },
});
