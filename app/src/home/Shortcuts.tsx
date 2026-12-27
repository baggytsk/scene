import { router } from 'expo-router';
import { Pressable, StyleSheet, View } from 'react-native';
import { Icon, Text, type IconName } from '../ui/kit';
import { color, radius, size, space, type } from '../ui/tokens';

/** 홈 바로가기 세 칸. reserve는 동방 예약이 여는 곳. 아직 모르면(pending) 누를 수 없다 */
export function Shortcuts({ reserve }: { reserve: { href: string; label?: string; pending?: boolean } }) {
  const items: { icon: IconName; label: string; hint?: string; pending?: boolean; href: string }[] = [
    { icon: 'events', label: '동방 예약', hint: reserve.label, pending: reserve.pending, href: reserve.href },
    { icon: 'ticket', label: '신청한 행사', href: '/me/applications' },
    { icon: 'scrap', label: '스크랩 행사', href: '/me/scraps' },
  ];
  return (
    <View style={{ flexDirection: 'row', gap: space.sm }}>
      {items.map((i) => (
        <Pressable key={i.label} accessibilityRole="button" accessibilityHint={i.hint} accessibilityState={{ busy: i.pending, disabled: i.pending }} disabled={i.pending} onPress={() => router.push(i.href as '/home')} style={({ pressed }) => [styles.item, (pressed || i.pending) && { opacity: i.pending ? 0.5 : 0.7 }]}>
          <View style={styles.icon}>
            <Icon name={i.icon} size={size.iconSm} color={color.subStrong} />
          </View>
          <Text style={[type.tiny, { textAlign: 'center' }]}>{i.label}</Text>
        </Pressable>
      ))}
    </View>
  );
}

const styles = StyleSheet.create({
  item: { flex: 1, alignItems: 'center', gap: 7, paddingVertical: 2 },
  icon: { width: 48, height: 48, borderRadius: radius.pill, backgroundColor: color.fill, alignItems: 'center', justifyContent: 'center' },
});
