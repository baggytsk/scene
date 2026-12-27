import { Pressable, StyleSheet, View } from 'react-native';
import { Badge, Icon, Section, Text } from '../ui/kit';
import { color, radius, size, space, type } from '../ui/tokens';
import { useFreeSlots, type FreeSlot } from './api';
import { rangeLabel } from './seoul';

/** 찬 시간 대신 권하는 가까운 빈 시간. 없거나 읽지 못하면 아무것도 보이지 않는다 */
export function FreeSlots({ clubId, resourceId, startsAt, hours, onPick }: {
  clubId: string;
  resourceId: string;
  startsAt: string;
  hours: number;
  onPick: (slot: FreeSlot) => void;
}) {
  const items = useFreeSlots(clubId, { resourceId, startsAt, hours }).data?.items ?? [];
  if (!items.length) return null;
  return (
    <View style={{ gap: space.sm }}>
      <Section title="가까운 빈 시간" />
      {items.map((s, i) => (
        <Pressable key={s.resourceId + s.startsAt} accessibilityRole="button" accessibilityHint="이 시간으로 바꾸기" onPress={() => onPick(s)} style={({ pressed }) => [styles.card, pressed && { opacity: 0.7 }]}>
          <View style={{ flex: 1, alignItems: 'flex-start', gap: space.xs }}>
            {i === 0 ? <Badge small label="추천" tone="applied" /> : null}
            <Text style={type.bodyStrong}>{rangeLabel(s.startsAt, s.endsAt)}</Text>
            <Text style={[type.rowSub, { color: color.sub }]}>{`${s.resourceName}, ${s.resourceId === resourceId ? '같은 공간' : '같은 시간'}`}</Text>
          </View>
          <Icon name="next" size={size.iconSm} color={color.faint} />
        </Pressable>
      ))}
    </View>
  );
}

const styles = StyleSheet.create({
  card: { flexDirection: 'row', alignItems: 'center', gap: space.md, borderRadius: radius.lg, backgroundColor: color.surface, paddingHorizontal: space.lg, paddingVertical: 14 },
});
