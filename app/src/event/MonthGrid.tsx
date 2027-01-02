import type { ReactNode } from 'react';
import { Pressable, View } from 'react-native';
import { addDays, dayLabel, monthOf, plusMonths, sundayOf, weekdayName } from '../reservation/seoul';
import { IconButton, StepButton, Text } from '../ui/kit';
import { color, radius, size, space, type } from '../ui/tokens';

/** 월 격자의 첫 날(1일이 든 주의 일요일). 여섯 주 = 42일 = 행사 목록 API의 상한 */
export const GRID_DAYS = 42;
export const gridStart = (month: string) => sundayOf(monthOf(month));

const DAY = 40;
const CELL = 44;
/** 목록과 함께 보는 달력은 조금 낮게 */
const DAY_LOW = 36;
const CELL_LOW = 40;

/**
 * 월 달력 (서울 날짜, 일요일 시작). 탐색 탭과 날짜 고르기가 함께 쓴다.
 * 다른 달 날짜는 흐리게 보이고, 누르면 그 달로 넘어간다.
 * count: 그날 행사 수. 있으면 회색 점. marked: 신청했다고 표시한 날은 진한 점. 고른 날은 바탕이 검어서 흰 점
 */
export function MonthGrid({
  month,
  selected,
  today,
  minDate,
  count,
  marked,
  right,
  low,
  onToday,
  onMonth,
  onSelect,
}: {
  month: string;
  selected?: string;
  today: string;
  minDate?: string;
  count?: (date: string) => number;
  marked?: (date: string) => boolean;
  /** 달 이름 줄 오른쪽 */
  right?: ReactNode;
  low?: boolean;
  /** 다른 달을 볼 때의 '오늘' */
  onToday?: () => void;
  onMonth: (month: string) => void;
  onSelect: (date: string) => void;
}) {
  const first = gridStart(month);
  const [year, m] = month.split('-').map(Number);
  const next = plusMonths(monthOf(month), 1);
  // 다음 달만 남은 줄은 그리지 않는다
  const weeks = Array.from({ length: GRID_DAYS / 7 }, (_, w) => addDays(first, w * 7)).filter((sunday) => sunday < next);
  const day = low ? DAY_LOW : DAY;
  return (
    <View>
      <View style={{ flexDirection: 'row', alignItems: 'center', flexWrap: 'wrap' }}>
        <Text style={type.section}>{`${year}년 ${m}월`}</Text>
        <View style={{ flexGrow: 1, flexDirection: 'row', alignItems: 'center', paddingLeft: space.xs }}>
          <IconButton quiet icon="back" name="앞 달" onPress={() => onMonth(plusMonths(monthOf(month), -1))} />
          <IconButton quiet icon="next" name="다음 달" onPress={() => onMonth(next)} />
          {onToday && monthOf(today) !== monthOf(month) ? (
            <Pressable accessibilityRole="button" onPress={onToday} hitSlop={8} style={({ pressed }) => [{ minHeight: 28, paddingVertical: 2, justifyContent: 'center', borderWidth: 1, borderColor: color.outline, borderRadius: radius.pill, paddingHorizontal: 10, marginLeft: space.xs }, pressed && { opacity: 0.7 }]}>
              <Text style={type.tiny}>오늘</Text>
            </Pressable>
          ) : null}
        </View>
        {right}
      </View>
      <View style={{ flexDirection: 'row', paddingBottom: space.sm }}>
        {[7, 1, 2, 3, 4, 5, 6].map((d) => (
          <Text key={d} style={[type.captionStrong, { flex: 1, textAlign: 'center', color: color.sub }]}>
            {weekdayName(d)}
          </Text>
        ))}
      </View>
      {weeks.map((sunday) => (
        <View key={sunday} style={{ flexDirection: 'row' }}>
          {Array.from({ length: 7 }, (_, i) => addDays(sunday, i)).map((date) => {
            const other = monthOf(date) !== monthOf(month);
            const n = count?.(date) ?? 0;
            const mine = n > 0 && !!marked?.(date);
            const on = date === selected && !other;
            const off = !!minDate && date < minDate;
            return (
              <Pressable
                key={date}
                accessibilityRole="button"
                accessibilityLabel={`${dayLabel(date)}${date === today ? ', 오늘' : ''}${n ? `, 행사 ${n}건` : ''}${mine ? ', 신청한 행사 있음' : ''}`}
                accessibilityState={{ selected: on, disabled: off }}
                disabled={off}
                onPress={() => {
                  if (other) onMonth(monthOf(date));
                  onSelect(date);
                }}
                style={{ flex: 1, height: low ? CELL_LOW : CELL, alignItems: 'center', justifyContent: 'center', opacity: off ? 0.3 : other ? 0.4 : 1 }}
              >
                <View
                  style={{
                    width: day,
                    height: day,
                    borderRadius: radius.pill,
                    alignItems: 'center',
                    justifyContent: 'center',
                    backgroundColor: on ? color.primary : date === today ? color.fillStrong : undefined,
                  }}
                >
                  <Text style={[on || date === today ? type.bodyStrong : type.menu, { color: on ? color.onPrimary : color.text }]}>{String(Number(date.slice(8)))}</Text>
                </View>
                {n ? <View style={{ position: 'absolute', bottom: 4, width: 6, height: 6, borderRadius: radius.pill, backgroundColor: on ? color.onPrimary : mine ? color.accent : color.faint }} /> : null}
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
export function TimePicker({ hour, minute, choices = MINUTES, wrap, onChange }: { hour: number; minute: number; /** 고를 수 있는 분 */ choices?: readonly number[]; /** 23시 다음이 0시 (날짜 없이 시각만 고를 때) */ wrap?: boolean; onChange: (hour: number, minute: number) => void }) {
  const minutes = choices.includes(minute) ? choices : [...choices, minute].sort((a, b) => a - b);
  return (
    <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: space.sm }}>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.xs }}>
        <StepButton dir="prev" name="한 시간 앞" disabled={!wrap && hour <= 0} onPress={() => onChange((hour + 23) % 24, minute)} />
        <Text style={[type.bodyStrong, { minWidth: 36, textAlign: 'center' }]}>{`${hour}시`}</Text>
        <StepButton dir="next" name="한 시간 뒤" disabled={!wrap && hour >= 23} onPress={() => onChange((hour + 1) % 24, minute)} />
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
              <Text style={[type.labelStrong, { color: on ? color.onPrimary : color.sub }]}>{String(m).padStart(2, '0')}</Text>
            </Pressable>
          );
        })}
      </View>
    </View>
  );
}
