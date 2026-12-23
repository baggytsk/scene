import { Pressable, View } from 'react-native';
import { addDays, dayLabel, mondayOf, monthOf, plusMonths, weekdayName } from '../reservation/seoul';
import { IconButton, StepButton, Text } from '../ui/kit';
import { color, radius, size, space, type } from '../ui/tokens';

/** 월 격자의 첫 날(1일이 든 주의 월요일). 여섯 주 = 42일 = 행사 목록 API의 상한 */
export const GRID_DAYS = 42;
export const gridStart = (month: string) => mondayOf(monthOf(month));

const DAY = 34;
const CELL = 52;
const MAX_DOTS = 3;

/**
 * 월 달력 (서울 날짜, 월요일 시작). 행사 탭과 날짜 고르기가 함께 쓴다.
 * count: 그날 행사 수 (점은 3개까지, 넘으면 +). marked: 신청한 행사가 있는 날 (첫 점을 테두리로)
 */
export function MonthGrid({
  month,
  selected,
  today,
  minDate,
  count,
  marked,
  onMonth,
  onSelect,
}: {
  month: string;
  selected?: string;
  today: string;
  minDate?: string;
  count?: (date: string) => number;
  marked?: (date: string) => boolean;
  onMonth: (month: string) => void;
  onSelect: (date: string) => void;
}) {
  const first = gridStart(month);
  const [year, m] = month.split('-').map(Number);
  const next = plusMonths(monthOf(month), 1);
  // 다음 달만 남은 줄은 그리지 않는다
  const weeks = Array.from({ length: GRID_DAYS / 7 }, (_, w) => addDays(first, w * 7)).filter((monday) => monday < next);
  return (
    <View>
      <View style={{ flexDirection: 'row', alignItems: 'center' }}>
        <Text style={[type.section, { flex: 1 }]}>{`${year}년 ${m}월`}</Text>
        <IconButton quiet icon="back" name="앞 달" onPress={() => onMonth(plusMonths(monthOf(month), -1))} />
        <IconButton quiet icon="next" name="다음 달" onPress={() => onMonth(next)} />
      </View>
      <View style={{ flexDirection: 'row', paddingBottom: space.sm }}>
        {[1, 2, 3, 4, 5, 6, 7].map((d) => (
          <Text key={d} style={[type.captionStrong, { flex: 1, textAlign: 'center', color: color.sub }]}>
            {weekdayName(d)}
          </Text>
        ))}
      </View>
      {weeks.map((monday) => (
        <View key={monday} style={{ flexDirection: 'row' }}>
          {Array.from({ length: 7 }, (_, i) => addDays(monday, i)).map((date, i) => {
            if (monthOf(date) !== monthOf(month)) {
              return <View key={date} style={{ flex: 1 }} />;
            }
            const n = count?.(date) ?? 0;
            const mine = n > 0 && !!marked?.(date);
            const on = date === selected;
            const off = !!minDate && date < minDate;
            return (
              <Pressable
                key={date}
                accessibilityRole="button"
                accessibilityLabel={`${dayLabel(date)}${date === today ? ', 오늘' : ''}${n ? `, 행사 ${n}건` : ''}${mine ? ', 신청한 행사 있음' : ''}`}
                accessibilityState={{ selected: on, disabled: off }}
                disabled={off}
                onPress={() => onSelect(date)}
                style={{ flex: 1, height: CELL, alignItems: 'center', gap: space.xs, opacity: off ? 0.3 : 1 }}
              >
                <View
                  style={{
                    width: DAY,
                    height: DAY,
                    borderRadius: radius.pill,
                    alignItems: 'center',
                    justifyContent: 'center',
                    backgroundColor: on ? color.primary : date === today ? color.fillStrong : undefined,
                  }}
                >
                  <Text style={[on || date === today ? type.bodyStrong : type.menu, { color: on ? color.onPrimary : i >= 5 ? color.sub : color.text }]}>{String(Number(date.slice(8)))}</Text>
                </View>
                <View style={{ flexDirection: 'row', gap: 2, height: 8, alignItems: 'center' }}>
                  {Array.from({ length: Math.min(n, MAX_DOTS) }, (_, i) => (
                    <View key={i} style={mine && i === 0 ? { width: 8, height: 8, borderRadius: radius.pill, borderWidth: 2, borderColor: color.accent } : { width: 6, height: 6, borderRadius: radius.pill, backgroundColor: color.accent }} />
                  ))}
                  {n > MAX_DOTS ? <Text style={[type.micro, { fontSize: 9, lineHeight: 9 }]}>+</Text> : null}
                </View>
              </Pressable>
            );
          })}
        </View>
      ))}
    </View>
  );
}

const MINUTES = [0, 15, 30, 45];

/** ‹ 시 › + 분. 15분 단위가 아닌 값으로 저장된 행사도 그 값을 잃지 않게 칩을 하나 더 보인다 */
export function TimePicker({ hour, minute, onChange }: { hour: number; minute: number; onChange: (hour: number, minute: number) => void }) {
  const minutes = MINUTES.includes(minute) ? MINUTES : [...MINUTES, minute].sort((a, b) => a - b);
  return (
    <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: space.sm }}>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.xs }}>
        <StepButton dir="prev" name="한 시간 앞" disabled={hour <= 0} onPress={() => onChange(hour - 1, minute)} />
        <Text style={[type.bodyStrong, { minWidth: 36, textAlign: 'center' }]}>{`${hour}시`}</Text>
        <StepButton dir="next" name="한 시간 뒤" disabled={hour >= 23} onPress={() => onChange(hour + 1, minute)} />
      </View>
      <View style={{ flexDirection: 'row', gap: space.xs }}>
        {minutes.map((m) => {
          const on = m === minute;
          return (
            <Pressable
              key={m}
              accessibilityRole="button"
              accessibilityLabel={`${m}분`}
              accessibilityState={{ selected: on }}
              onPress={() => onChange(hour, m)}
              style={{ width: 40, height: size.touch, borderRadius: radius.md, alignItems: 'center', justifyContent: 'center', backgroundColor: on ? color.primary : color.fill }}
            >
              <Text style={[type.labelStrong, { color: on ? color.onPrimary : color.subOnFill }]}>{String(m).padStart(2, '0')}</Text>
            </Pressable>
          );
        })}
      </View>
    </View>
  );
}
