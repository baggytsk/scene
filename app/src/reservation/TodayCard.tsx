import { router } from 'expo-router';
import { Pressable, StyleSheet, View } from 'react-native';
import { nearDay } from '../ui/blocks';
import { Badge, Icon, Text } from '../ui/kit';
import { color, radius, size, space, type } from '../ui/tokens';
import type { Upcoming } from './api';
import { STATUSES } from './codes';
import { seoulDate, timeLabel } from './seoul';

/** 가장 가까운 예약 한 장. 없으면 예약하러 가기 (onReserve가 있을 때만 버튼) */
export function TodayCard({ next, showClub, onReserve }: { next?: Upcoming; showClub?: boolean; onReserve?: () => void }) {
  if (!next) {
    return (
      <View style={[styles.card, { gap: space.lg }]}>
        <View style={styles.clock}>
          <Icon name="clock" color={color.subStrong} />
        </View>
        <View style={{ flex: 1, gap: 2 }}>
          <Text style={type.bodyStrong}>오늘 일정이 없어요</Text>
          <Text style={[type.rowSub, { color: color.sub }]}>{onReserve ? '다음 연습을 예약해 보세요' : '연습을 예약하면 여기에 보여요'}</Text>
        </View>
        {onReserve ? (
          <Pressable accessibilityRole="button" onPress={onReserve} style={({ pressed }) => [styles.pill, pressed && { opacity: 0.7 }]}>
            <Text style={[type.captionStrong, { color: color.onPrimary }]}>예약하기</Text>
          </Pressable>
        ) : null}
      </View>
    );
  }
  const { reservation: r, club, resourceName } = next;
  const confirmed = r.status === 'CONFIRMED';
  return (
    <Pressable accessibilityRole="button" onPress={() => router.push(`/clubs/${club.clubId}/reservations/${r.reservationId}`)} style={({ pressed }) => [styles.card, pressed && { opacity: 0.7 }]}>
      <View style={{ minWidth: 68, gap: 2 }}>
        <Text style={[type.tiny, { color: color.sub }]}>{nearDay(seoulDate(r.startsAt))}</Text>
        <Text style={type.number}>{timeLabel(r.startsAt)}</Text>
      </View>
      <View style={styles.rule} />
      <View style={{ flex: 1, gap: 2 }}>
        <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.sm }}>
          <Text style={[type.rowTitle, { flex: 1 }]} numberOfLines={1}>
            {r.memo || '연습실 예약'}
          </Text>
          <Badge tone={confirmed ? 'strong' : 'default'} label={confirmed ? '예약 확정' : STATUSES.PENDING} />
        </View>
        <Text style={[type.rowSub, { color: color.sub }]} numberOfLines={1}>
          {showClub ? `${club.name}, ${resourceName}` : `${resourceName}, ${r.mine ? '내 예약' : '함께하는 예약'}`}
        </Text>
      </View>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  card: { flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 92, borderRadius: radius.xl, backgroundColor: color.surface, paddingHorizontal: space.xl, paddingVertical: space.lg },
  clock: { width: 52, height: 52, borderRadius: radius.pill, backgroundColor: color.fill, alignItems: 'center', justifyContent: 'center' },
  rule: { width: 1, alignSelf: 'stretch', backgroundColor: color.lineStrong, marginRight: space.xs },
  pill: { minWidth: 72, height: size.touch, borderRadius: radius.pill, backgroundColor: color.primary, alignItems: 'center', justifyContent: 'center', paddingHorizontal: 14 },
});
