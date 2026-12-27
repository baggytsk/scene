import { Pressable, View } from 'react-native';
import { Chip, Icon, Note, Text } from '../ui/kit';
import { color, radius, size, space, type } from '../ui/tokens';
import type { Reservation } from './api';
import { overlaps, slotRange, timeLabel, toIso, weekday, weekdayName } from './seoul';

/** 최대가 이 시간 이하면 칩을 모두 펼치고, 넘으면 1~3시간 칩 옆에 더하고 빼는 버튼을 둔다 */
const ALL_CHIPS = 4;
const QUICK = 3;

/** 이 칸부터 이어서 쓸 수 있는 가장 긴 시간 (다음 예약 앞까지, limit 안에서) */
export function longestFrom(items: Reservation[], date: string, hour: number, limit: number): number {
  const [from] = slotRange(date, hour);
  let n = 0;
  while (n < limit && !items.some((r) => overlaps(r.startsAt, r.endsAt, from, from + (n + 1) * 3600_000))) n++;
  return n;
}

/** 고른 시간과 길이 (시간표 · 예약 신청이 함께 쓴다). 최대는 제품 고정값이 아니라 공간마다 운영진이 정한 값이다 */
export function HoursPicker({ date, hour, hours, limit, longest, note, onChange }: {
  date: string;
  hour: number;
  hours: number;
  /** 한 번에 쓸 수 있는 시간 (공간 설정, 없으면 24) */
  limit: number;
  /** 다음 예약 때문에 실제로 고를 수 있는 시간 */
  longest: number;
  /** 최대를 알려 줄 때 (제한 없음 · 승인 권한자는 false) */
  note: boolean;
  onChange: (hours: number) => void;
}) {
  const start = timeLabel(toIso(date, hour));
  const stepper = limit > ALL_CHIPS && longest > QUICK;
  const chips = Array.from({ length: Math.min(longest, stepper ? QUICK : ALL_CHIPS) }, (_, i) => i + 1);
  const long = hours > QUICK;
  const tint = long ? color.onPrimary : color.subStrong;
  return (
    <View>
      <Text style={[type.tinySub, { color: color.sub }]}>예약 시간</Text>
      <Text accessibilityRole="header" accessibilityLiveRegion="polite" style={[type.section, { paddingTop: 2, paddingBottom: space.sm }]}>{`${weekdayName(weekday(date))}요일 ${start}–${hour + hours > 24 ? `다음 날 ${timeLabel(toIso(date, hour + hours))}` : hour + hours === 24 ? '24:00' : timeLabel(toIso(date, hour + hours))}, ${hours}시간`}</Text>
      {/* 가장 좁은 화면(375)에서 길이 조절까지 한 줄에 들어가는 간격 */}
      <View style={{ flexDirection: 'row', flexWrap: 'wrap', columnGap: 6, rowGap: space.sm }}>
        {chips.map((n) => (
          <Chip key={n} label={`${n}시간`} on={n === hours} onPress={() => onChange(n)} />
        ))}
        {stepper ? (
          <View style={{ flexDirection: 'row', alignItems: 'center', height: size.chip, borderRadius: radius.pill, backgroundColor: long ? color.primary : color.fill }}>
            <Step icon="minus" name="한 시간 줄이기" tint={tint} disabled={!long} onPress={() => onChange(hours - 1)} />
            <Text accessibilityLiveRegion="polite" style={[long ? type.labelStrong : type.label, { color: tint }]}>{`${long ? hours : QUICK + 1}시간`}</Text>
            <Step icon="plus" name={long ? '한 시간 늘리기' : `${QUICK + 1}시간으로`} tint={tint} disabled={hours >= longest} onPress={() => onChange(long ? hours + 1 : QUICK + 1)} />
          </View>
        ) : null}
      </View>
      <View style={{ paddingTop: space.sm }}>
        <Note>{longest < limit ? `뒤에 예약이 있어 ${longest}시간까지 쓸 수 있어요.` : note ? `한 번에 최대 ${limit}시간까지 예약할 수 있어요.` : `${start}에 시작해요.`}</Note>
      </View>
    </View>
  );
}

function Step({ icon, name, tint, disabled, onPress }: { icon: 'minus' | 'plus'; name: string; tint: string; disabled: boolean; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={name} accessibilityState={{ disabled }} disabled={disabled} onPress={onPress} style={{ width: size.touch, height: size.touch, alignItems: 'center', justifyContent: 'center', opacity: disabled ? 0.4 : 1 }}>
      <Icon name={icon} size={size.iconXs} color={tint} />
    </Pressable>
  );
}
