import { useEffect, useRef } from 'react';
import { Pressable, ScrollView, StyleSheet, View, type ScrollViewInstance } from 'react-native';
import { Text } from '../ui/kit';
import { color, radius, space, type } from '../ui/tokens';
import type { Reservation } from './api';
import { addDays, dayLabel, overlaps, seoulHour, slotRange, todaySeoul, weekday, weekdayName } from './seoul';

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

/** 블록 안 글자: 목적(없으면 이름) + '19–21' */
function textOf(r: Reservation): [string, string] {
  const start = seoulHour(r.startsAt);
  const hours = `${start}–${seoulHour(r.endsAt) || 24}`;
  if (r.kind === 'BLOCK') return ['막힘', hours];
  if (r.status === 'PENDING') return ['대기', hours];
  return [r.memo || (r.mine ? '내 예약' : (r.owner?.nickname ?? '')), hours];
}

function BlockText({ item, tint }: { item: Reservation; tint: string }) {
  const [name, hours] = textOf(item);
  return (
    <>
      <Text style={[styles.blockName, { color: tint }]} numberOfLines={1} ellipsizeMode="clip">
        {name}
      </Text>
      <Text style={[styles.blockHours, { color: tint }]} numberOfLines={1} ellipsizeMode="clip">
        {hours}
      </Text>
    </>
  );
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
  /** 예약하려고 고른 빈 칸 */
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
                <View pointerEvents="none" style={[styles.block, styles.selected, { top: selected.hour * ROW + 3, height: ROW - 6 }]}>
                  <Text style={styles.blockName}>선택</Text>
                  <Text style={styles.blockHours}>{`${selected.hour}–${selected.hour + 1}`}</Text>
                </View>
              ) : null}
              {piecesOf(confirmed, d).map(({ item, top, height }) => (
                <View
                  key={item.reservationId}
                  pointerEvents="none"
                  style={[styles.block, item.kind === 'BLOCK' ? styles.blocked : styles.taken, item.mine && styles.mine, { top: top + 3, height: height - 6 }]}
                >
                  <BlockText item={item} tint={item.kind !== 'BLOCK' && item.mine ? color.onPrimary : color.subOnFill} />
                </View>
              ))}
              {piecesOf(pending, d).map(({ item, top, height }) =>
                item.mine ? (
                  // 내 대기는 점선 블록으로 (내 신청을 칸에서 바로 알아보게)
                  <View key={item.reservationId} pointerEvents="none" style={[styles.block, styles.myPending, { top: top + 3, height: height - 6 }]}>
                    <BlockText item={item} tint={color.text} />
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
  headRow: { flexDirection: 'row', paddingBottom: space.sm, borderBottomWidth: 1, borderBottomColor: color.line },
  head: { ...type.captionStrong, flex: 1, textAlign: 'center', color: color.sub },
  todayHead: { color: color.text, fontFamily: type.headerTitle.fontFamily },
  hourCol: { width: 28 },
  hour: { ...type.gridName, height: ROW, color: color.sub, paddingTop: 2 },
  col: { flex: 1, borderLeftWidth: 1, borderLeftColor: color.line, position: 'relative' },
  cell: { height: ROW, borderBottomWidth: 1, borderBottomColor: color.line },
  dim: { backgroundColor: color.surface },
  block: { position: 'absolute', left: 2, right: 2, borderRadius: radius.md, paddingTop: 5, alignItems: 'center', overflow: 'hidden' },
  taken: { backgroundColor: color.fillStrong },
  mine: { backgroundColor: color.primary },
  blocked: { backgroundColor: color.fill, borderWidth: 1, borderColor: color.faint, borderStyle: 'dashed' },
  selected: { backgroundColor: color.bg, borderWidth: 1.5, borderColor: color.accent },
  blockName: { ...type.gridName, textAlign: 'center' },
  blockHours: { ...type.gridHours, textAlign: 'center' },
  pending: { position: 'absolute', right: 1, width: 4, borderRadius: 2, backgroundColor: color.faint },
  myPending: { backgroundColor: color.bg, borderWidth: 1.5, borderColor: color.text, borderStyle: 'dashed' },
});
