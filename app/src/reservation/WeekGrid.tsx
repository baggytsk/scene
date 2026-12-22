import { useEffect, useRef } from 'react';
import { Pressable, ScrollView, StyleSheet, View, type ScrollViewInstance } from 'react-native';
import { Text } from '../ui/kit';
import { color, radius, type } from '../ui/tokens';
import type { Reservation } from './api';
import { addDays, dayLabel, overlaps, slotRange, todaySeoul, weekday, weekdayName } from './seoul';

const ROW = 32;
const HOURS = Array.from({ length: 24 }, (_, h) => h);
/** 열 때 보이는 첫 시각 (저녁 연습 시간대) */
const FIRST_VISIBLE_HOUR = 17;

type Piece = { item: Reservation; top: number; height: number };

/** 그날에 걸친 예약을 그날 0~24시로 잘라 블록 위치로 */
function piecesOf(items: Reservation[], date: string): Piece[] {
  const [dayStart] = slotRange(date, 0);
  const dayEnd = dayStart + 24 * 3600_000;
  return items
    .filter((r) => overlaps(r.startsAt, r.endsAt, dayStart, dayEnd))
    .map((item) => {
      const from = Math.max(Date.parse(item.startsAt), dayStart);
      const to = Math.min(Date.parse(item.endsAt), dayEnd);
      return { item, top: ((from - dayStart) / 3600_000) * ROW, height: ((to - from) / 3600_000) * ROW };
    });
}

/** 블록 안 글자: 앞 2자. 2시간 이상이면 둘째 줄 */
function textOf(r: Reservation, tall: boolean): string {
  if (r.kind === 'BLOCK') {
    return '막힘';
  }
  const first = r.mine ? '내' : (r.owner?.nickname ?? '').slice(0, 2);
  if (!tall) return first;
  return `${first}\n${r.recurrenceId ? '정기' : (r.memo ?? '').slice(0, 2)}`;
}

/**
 * 시간표 주간 격자 7열 (S-35). 한 예약은 여러 시간이어도 블록 하나.
 * 내 예약 잉크 · 다른 팀 회색 · 빈 칸 선만 · 선택한 칸 테두리(accent) · 차단 점선 '막힘' · 내 대기 점선 블록 · 남의 대기 가는 줄 · 오늘은 요일 글만 진하게.
 * 칸을 누르면 onPressSlot
 */
export function WeekGrid({
  monday,
  items,
  dimmed,
  selected,
  onPressSlot,
}: {
  monday: string;
  items: Reservation[];
  dimmed: (date: string, hour: number) => boolean;
  /** 시트가 열린 칸 */
  selected?: { date: string; hour: number } | null;
  onPressSlot: (date: string, hour: number) => void;
}) {
  const scroll = useRef<ScrollViewInstance>(null);
  const today = todaySeoul();
  const days = Array.from({ length: 7 }, (_, i) => addDays(monday, i));
  const confirmed = items.filter((r) => r.status === 'CONFIRMED');
  // 내 대기 블록을 먼저 그려 남의 대기 줄이 그 위에 보이게
  const pending = items.filter((r) => r.status === 'PENDING').sort((a, b) => Number(b.mine) - Number(a.mine));

  useEffect(() => {
    const timer = setTimeout(() => scroll.current?.scrollTo({ y: FIRST_VISIBLE_HOUR * ROW - 8, animated: false }), 0);
    return () => clearTimeout(timer);
  }, [monday]);

  return (
    <View style={{ flex: 1 }}>
      <View style={styles.headRow}>
        <View style={styles.hourCol} />
        {days.map((d) => (
          <Text key={d} style={[styles.head, d === today && styles.todayHead]} numberOfLines={2}>
            {`${weekdayName(weekday(d))}\n${Number(d.slice(8))}`}
          </Text>
        ))}
      </View>
      <ScrollView ref={scroll}>
        <View style={{ flexDirection: 'row' }}>
          <View style={styles.hourCol}>
            {HOURS.map((h) => (
              <Text key={h} style={styles.hour}>
                {h}
              </Text>
            ))}
          </View>
          {days.map((d) => (
            <View key={d} style={styles.col}>
              {HOURS.map((h) => (
                <Pressable
                  key={h}
                  accessibilityRole="button"
                  accessibilityLabel={`${dayLabel(d)} ${h}시`}
                  onPress={() => onPressSlot(d, h)}
                  style={[styles.cell, dimmed(d, h) && styles.dim]}
                />
              ))}
              {selected?.date === d ? (
                <View pointerEvents="none" style={[styles.block, styles.selected, { top: selected.hour * ROW, height: ROW - 2 }]} />
              ) : null}
              {piecesOf(confirmed, d).map(({ item, top, height }) => (
                <View
                  key={item.reservationId}
                  pointerEvents="none"
                  style={[styles.block, item.kind === 'BLOCK' ? styles.blocked : styles.taken, item.mine && styles.mine, { top, height: height - 2 }]}
                >
                  <Text style={[styles.blockText, item.kind === 'BLOCK' ? styles.onBlocked : item.mine ? styles.onMine : styles.onTaken]} numberOfLines={2}>
                    {textOf(item, height >= ROW * 2)}
                  </Text>
                </View>
              ))}
              {piecesOf(pending, d).map(({ item, top, height }) =>
                item.mine ? (
                  // 내 대기는 점선 블록으로 (내 신청을 칸에서 바로 알아보게)
                  <View key={item.reservationId} pointerEvents="none" style={[styles.block, styles.myPending, { top, height: height - 2 }]}>
                    <Text style={styles.blockText} numberOfLines={2}>
                      대기
                    </Text>
                  </View>
                ) : (
                  <View key={item.reservationId} pointerEvents="none" style={[styles.pending, { top: top + 2, height: height - 4 }]} />
                ),
              )}
            </View>
          ))}
        </View>
      </ScrollView>
    </View>
  );
}

const styles = StyleSheet.create({
  headRow: { flexDirection: 'row', paddingBottom: 6, borderBottomWidth: 1, borderBottomColor: color.line },
  head: { ...type.caption, flex: 1, textAlign: 'center', color: color.sub },
  todayHead: { color: color.text, fontFamily: type.headerTitle.fontFamily },
  hourCol: { width: 24 },
  hour: { ...type.micro, height: ROW, color: color.sub, paddingTop: 2 },
  col: { flex: 1, borderLeftWidth: 1, borderLeftColor: color.line, position: 'relative' },
  cell: { height: ROW, borderBottomWidth: 1, borderBottomColor: color.line },
  dim: { backgroundColor: color.surface },
  block: { position: 'absolute', left: 2, right: 3, borderRadius: radius.sm, paddingHorizontal: 3, paddingTop: 3, overflow: 'hidden' },
  taken: { backgroundColor: color.fillStrong },
  mine: { backgroundColor: color.primary },
  blocked: { backgroundColor: color.fill, borderWidth: 1, borderColor: color.faint, borderStyle: 'dashed' },
  selected: { backgroundColor: color.bg, borderWidth: 1.5, borderColor: color.accent },
  blockText: { ...type.micro },
  onTaken: { color: color.subOnFill },
  onMine: { color: color.onPrimary },
  onBlocked: { color: color.subOnFill },
  pending: { position: 'absolute', right: 1, width: 4, borderRadius: 2, backgroundColor: color.faint },
  myPending: { backgroundColor: color.bg, borderWidth: 1.5, borderColor: color.text, borderStyle: 'dashed' },
});
