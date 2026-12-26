import { useEffect, useRef } from 'react';
import { Pressable, ScrollView, StyleSheet, View, type ScrollViewInstance } from 'react-native';
import { Text } from '../ui/kit';
import { color, radius, space, type } from '../ui/tokens';
import type { Reservation } from './api';
import { personName } from './codes';
import { addDays, dayLabel, overlaps, slotRange, todaySeoul, weekday, weekdayName } from './seoul';

const ROW = 46;
const HOURS = Array.from({ length: 24 }, (_, h) => h);
/** 열 때 보이는 첫 시각 (저녁 연습 시간대) */
const FIRST_VISIBLE_HOUR = 15;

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

/** 블록 안 글자: 제목(없으면 이름). 시각은 왼쪽 눈금에 있다 */
function textOf(r: Reservation): string {
  if (r.kind === 'BLOCK') return r.maintenance ? '점검' : '차단';
  if (r.status === 'PENDING') return '대기';
  return r.memo || (r.mine ? '내 예약' : (r.owner ? personName(r.owner) : ''));
}

function BlockText({ item, tint }: { item: Reservation; tint: string }) {
  return (
    <Text style={[styles.blockName, { color: tint }]} numberOfLines={2} ellipsizeMode="clip">
      {textOf(item)}
    </Text>
  );
}

/**
 * 시간표 주간 격자 7열 (S-35). 한 예약은 여러 시간이어도 블록 하나.
 * 내 예약 잉크 · 다른 예약 회색 · 승인 대기 흰 바탕 + 테두리(내 것은 진하게) · 차단 옅은 회색 · 고른 칸 잉크 테두리.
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
  /** 예약하려고 고른 빈 칸 */
  selected?: { date: string; hour: number; hours: number } | null;
  onPressSlot: (date: string, hour: number) => void;
}) {
  const scroll = useRef<ScrollViewInstance>(null);
  const today = todaySeoul();
  const days = Array.from({ length: 7 }, (_, i) => addDays(monday, i));
  const confirmed = items.filter((r) => r.status === 'CONFIRMED');
  // 같은 시간에 여럿이 기다리면 내 것이 위에 보이게
  const pending = items.filter((r) => r.status === 'PENDING').sort((a, b) => Number(a.mine) - Number(b.mine));

  useEffect(() => {
    const timer = setTimeout(() => scroll.current?.scrollTo({ y: FIRST_VISIBLE_HOUR * ROW - 8, animated: false }), 0);
    return () => clearTimeout(timer);
  }, [monday]);

  // 고르면 아래 칸이 생기며 격자가 낮아진다: 고른 칸이 가려지지 않게 그 앞 한 시간부터 보인다
  const pickedHour = selected?.hour;
  useEffect(() => {
    if (pickedHour === undefined) return;
    const timer = setTimeout(() => scroll.current?.scrollTo({ y: Math.max(0, (pickedHour - 2) * ROW), animated: true }), 50);
    return () => clearTimeout(timer);
  }, [pickedHour]);

  return (
    <View style={{ flex: 1 }}>
      <View style={styles.headRow}>
        <View style={styles.hourCol} />
        {days.map((d) => (
          <Text key={d} style={[styles.head, d === today && styles.todayHead]}>
            {weekdayName(weekday(d))}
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
                <View pointerEvents="none" style={[styles.block, styles.selected, { top: selected.hour * ROW + 3, height: Math.min(selected.hours, 24 - selected.hour) * ROW - 6 }]}>
                  <Text style={styles.blockName}>선택</Text>
                </View>
              ) : null}
              {piecesOf(confirmed, d).map(({ item, top, height }) => (
                <View
                  key={item.reservationId}
                  pointerEvents="none"
                  style={[styles.block, item.kind === 'BLOCK' ? styles.blocked : styles.taken, item.mine && styles.mine, { top: top + 3, height: height - 6 }]}
                >
                  <BlockText item={item} tint={item.kind !== 'BLOCK' && item.mine ? color.onPrimary : color.sub} />
                </View>
              ))}
              {piecesOf(pending, d).map(({ item, top, height }) => (
                <View key={item.reservationId} pointerEvents="none" style={[styles.block, styles.pending, item.mine && styles.myPending, { top: top + 3, height: height - 6 }]}>
                  <BlockText item={item} tint={item.mine ? color.text : color.sub} />
                </View>
              ))}
            </View>
          ))}
        </View>
      </ScrollView>
    </View>
  );
}

const styles = StyleSheet.create({
  headRow: { flexDirection: 'row', paddingBottom: space.sm, borderBottomWidth: 1, borderBottomColor: color.line },
  head: { ...type.captionStrong, flex: 1, textAlign: 'center', color: color.sub },
  todayHead: { color: color.text, fontFamily: type.headerTitle.fontFamily },
  hourCol: { width: 28 },
  hour: { ...type.gridName, height: ROW, color: color.sub, paddingTop: 2 },
  col: { flex: 1, borderLeftWidth: 1, borderLeftColor: color.lineStrong, position: 'relative' },
  cell: { height: ROW, borderBottomWidth: 1, borderBottomColor: color.lineStrong },
  dim: { backgroundColor: color.surface },
  block: { position: 'absolute', left: 2, right: 2, borderRadius: radius.md, alignItems: 'center', justifyContent: 'center', overflow: 'hidden' },
  taken: { backgroundColor: color.fillStrong },
  mine: { backgroundColor: color.primary },
  blocked: { backgroundColor: color.fill },
  selected: { backgroundColor: color.bg, borderWidth: 1.5, borderColor: color.accent },
  blockName: { ...type.gridName, textAlign: 'center' },
  pending: { backgroundColor: color.bg, borderWidth: 1, borderColor: color.outline },
  myPending: { borderColor: color.text },
});
