import { Pressable, Text, View } from 'react-native';
import { colors } from '../ui/kit';
import { addDays, dayLabel } from './seoul';

/**
 * ‹ 날짜 › · ‹ 시 › (서울 시각). 날짜 라이브러리 없이 차단 · 정기 예약이 함께 쓴다.
 * step: 날짜를 몇 일씩 넘길지 (정기 예약 시작일은 7). hour를 주지 않으면 날짜만
 */
export function DateHourPicker({
  label,
  date,
  hour,
  step = 1,
  minDate,
  maxDate,
  minHour = 0,
  maxHour = 23,
  onChange,
}: {
  label: string;
  date: string;
  hour?: number;
  step?: number;
  minDate?: string;
  maxDate?: string;
  minHour?: number;
  maxHour?: number;
  onChange: (date: string, hour: number) => void;
}) {
  const prev = addDays(date, -step);
  const next = addDays(date, step);
  const h = hour ?? 0;
  return (
    <View style={{ gap: 6 }}>
      <Text style={{ fontSize: 14, fontWeight: '600' }}>{label}</Text>
      {/* 좁은 화면에서는 시 묶음이 통째로 아래 줄로 간다 */}
      <View style={{ flexDirection: 'row', alignItems: 'center', columnGap: 20, rowGap: 8, flexWrap: 'wrap' }}>
        <View style={{ flexDirection: 'row', alignItems: 'center', gap: 8 }}>
          <Step label="‹" name={`${label} 앞 날`} disabled={!!minDate && prev < minDate} onPress={() => onChange(prev, h)} />
          <Text style={{ fontSize: 17, minWidth: 92, textAlign: 'center' }}>{dayLabel(date)}</Text>
          <Step label="›" name={`${label} 뒤 날`} disabled={!!maxDate && next > maxDate} onPress={() => onChange(next, h)} />
        </View>
        {hour !== undefined ? (
          <View style={{ flexDirection: 'row', alignItems: 'center', gap: 8 }}>
            <Step label="‹" name={`${label} 한 시간 앞`} disabled={h <= minHour} onPress={() => onChange(date, h - 1)} />
            <Text style={{ fontSize: 17, minWidth: 56, textAlign: 'center' }}>{`${String(h).padStart(2, '0')}:00`}</Text>
            <Step label="›" name={`${label} 한 시간 뒤`} disabled={h >= maxHour} onPress={() => onChange(date, h + 1)} />
          </View>
        ) : null}
      </View>
    </View>
  );
}

/** ‹ N › 숫자 하나 (시 · 주 수) */
export function NumberStepper({
  label,
  value,
  min,
  max,
  format,
  onChange,
}: {
  label: string;
  value: number;
  min: number;
  max: number;
  format: (n: number) => string;
  onChange: (n: number) => void;
}) {
  return (
    <View style={{ gap: 6 }}>
      <Text style={{ fontSize: 14, fontWeight: '600' }}>{label}</Text>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: 8 }}>
        <Step label="‹" name={`${label} 줄이기`} disabled={value <= min} onPress={() => onChange(value - 1)} />
        <Text style={{ fontSize: 17, minWidth: 72, textAlign: 'center' }}>{format(value)}</Text>
        <Step label="›" name={`${label} 늘리기`} disabled={value >= max} onPress={() => onChange(value + 1)} />
      </View>
    </View>
  );
}

function Step({ label, name, onPress, disabled }: { label: string; name: string; onPress: () => void; disabled?: boolean }) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={name}
      accessibilityState={{ disabled }}
      onPress={disabled ? undefined : onPress}
      style={{ width: 40, height: 40, borderRadius: 20, borderWidth: 1, borderColor: colors.line, alignItems: 'center', justifyContent: 'center', opacity: disabled ? 0.3 : 1 }}
    >
      <Text style={{ fontSize: 20 }}>{label}</Text>
    </Pressable>
  );
}
