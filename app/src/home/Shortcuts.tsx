import { router } from 'expo-router';
import { Pressable, StyleSheet, View } from 'react-native';
import { Icon, Text, useStacked, type IconName } from '../ui/kit';
import { color, radius, space, type } from '../ui/tokens';

/** 홈 바로가기 세 칸. reserve는 동방 예약이 여는 곳. 아직 모르면(pending) 누를 수 없다 */
export function Shortcuts({ reserve }: { reserve: { href: string; label?: string; pending?: boolean } }) {
  // 글자를 많이 키우면 위아래로
  const under = useStacked();
  const items: { icon: IconName; label: string; hint?: string; pending?: boolean; href: string }[] = [
    { icon: 'events', label: '동방 예약', hint: reserve.label, pending: reserve.pending, href: reserve.href },
    { icon: 'ticket', label: '신청한 행사', href: '/me/applications' },
    { icon: 'scrap', label: '스크랩', href: '/me/scraps' },
  ];
  return (
    <View style={{ flexDirection: under ? 'column' : 'row', gap: space.sm }}>
      {items.map((i) => (
        <Pressable key={i.label} accessibilityRole="button" accessibilityHint={i.hint} accessibilityState={{ busy: i.pending, disabled: i.pending }} disabled={i.pending} onPress={() => router.push(i.href as '/home')} style={({ pressed }) => [styles.item, !under && { flexGrow: 1, flexShrink: 1 }, (pressed || i.pending) && { opacity: i.pending ? 0.5 : 0.7 }]}>
          <Icon name={i.icon} size={18} color={color.subStrong} />
          <Text style={[type.segmentOn, { flexShrink: 1 }]} numberOfLines={1}>{i.label}</Text>
        </Pressable>
      ))}
    </View>
  );
}

const styles = StyleSheet.create({
  item: { minHeight: 46, flexDirection: 'row', alignItems: 'center', justifyContent: 'center', gap: 6, paddingHorizontal: space.xs, paddingVertical: space.sm, borderRadius: radius.md, backgroundColor: color.fill },
});
