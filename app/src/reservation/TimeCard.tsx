import { StyleSheet, View } from 'react-native';
import { Badge, Text } from '../ui/kit';
import { color, radius, space, type } from '../ui/tokens';
import { addDays, dayLabel, hoursBetween, rangeLabel, seoulDate, timeLabel } from './seoul';

/** 검정 예약 카드: 공간, 큰 시각, 날짜와 길이 (예약 신청 · 상세). 하루를 넘는 차단과 점검은 기간을 그대로 적는다 */
export function TimeCard({ name, startsAt, endsAt, badge, done }: { name: string; startsAt: string; endsAt: string; badge?: string; /** 확정: 초록 배지 */ done?: boolean }) {
  const hours = hoursBetween(startsAt, endsAt);
  const day = seoulDate(startsAt);
  const midnight = timeLabel(endsAt) === '00:00' && seoulDate(endsAt) === addDays(day, 1);
  const overnight = !midnight && seoulDate(endsAt) !== day;
  const long = hours > 24;
  return (
    <View style={styles.card}>
      <View style={styles.top}>
        <Text style={[type.bodyStrong, { color: color.onPrimary, flexShrink: 1 }]}>{name}</Text>
        {badge ? <Badge label={badge} tone={done ? 'applied' : 'white'} /> : null}
      </View>
      <Text maxFontSizeMultiplier={long ? undefined : 1.5} style={[long ? type.section : styles.time, { color: color.onPrimary }]}>{long ? rangeLabel(startsAt, endsAt) : `${timeLabel(startsAt)}–${midnight ? '24:00' : timeLabel(endsAt)}`}</Text>
      {long ? null : (
        <View style={styles.top}>
          <Text style={[type.rowSub, { color: color.subOnPrimary, flexShrink: 1 }]}>{`${dayLabel(day)}, ${hours}시간`}</Text>
          {overnight ? <Badge label="자정 넘김" tone="white" /> : null}
        </View>
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  card: { borderRadius: radius.sheet, backgroundColor: color.primary, padding: space.xl, gap: space.sm },
  top: { flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', justifyContent: 'space-between', gap: space.sm },
  time: { ...type.title, fontSize: 28, lineHeight: 36 },
});
