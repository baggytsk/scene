import { useEffect, useRef } from 'react';
import { Pressable, ScrollView, StyleSheet, View, type ScrollViewInstance } from 'react-native';
import { isWeb } from '../auth/tokens';
import { Text } from '../ui/kit';
import { color, radius, space, type } from '../ui/tokens';
import type { Reservation } from './api';
import { personName } from './codes';
import { addDays, dayLabel, overlaps, slotRange, todaySeoul, weekday, weekdayName } from './seoul';

const ROW = 44;
/** 칸 크기가 정해져 있어 격자 안 글자는 이만큼만 커진다. 누르면 시트와 아래 글에서 크게 읽는다 */
const MAX_SCALE = 1.2;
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
  if (r.status === 'PENDING') return isWeb ? '대기' : '승인 대기';
  // 앱은 아래 색 설명이 없어 칸에 내 예약이라고 적는다
  if (r.mine && !isWeb) return '내 예약';
  return r.memo || (r.mine ? '내 예약' : (r.owner ? personName(r.owner) : ''));
}

function BlockText({ item, tint, height }: { item: Reservation; tint: string; height: number }) {
  return (
    <Text maxFontSizeMultiplier={MAX_SCALE} style={[styles.blockName, { color: tint }]} numberOfLines={Math.max(1, Math.floor(height / 20))} ellipsizeMode="clip">
      {textOf(item)}
    </Text>
  );
}

/**
 * 시간표 주간 격자 7열 (S-35). 한 예약은 여러 시간이어도 블록 하나.
 * 내 예약 잉크 · 다른 예약 회색 · 승인 대기 흰 바탕 + 테두리(내 것은 진하게) · 차단 진한 회색 · 고른 칸 잉크 테두리.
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

  // 고르면 아래 칸이 생기며 격자가 낮아진다: 작은 화면에서도 보이게 고른 칸을 맨 위로
  const pickedHour = selected?.hour;
  useEffect(() => {
    if (pickedHour === undefined) return;
    const timer = setTimeout(() => scroll.current?.scrollTo({ y: Math.max(0, pickedHour * ROW - 8), animated: true }), 50);
    return () => clearTimeout(timer);
  }, [pickedHour]);

  return (
    <View style={{ flex: 1 }}>
      <View style={styles.headRow}>
        <View style={styles.hourCol} />
        {days.map((d) => (
          <Text key={d} maxFontSizeMultiplier={MAX_SCALE} style={[styles.head, d === today && styles.todayHead]}>
            {`${weekdayName(weekday(d))}\n`}
            <Text style={[type.labelStrong, d === today ? { color: color.able } : null]}>{String(Number(d.slice(8)))}</Text>
          </Text>
        ))}
      </View>
      <ScrollView ref={scroll} nestedScrollEnabled>
        <View style={{ flexDirection: 'row' }}>
          <View style={styles.hourCol}>
            {HOURS.map((h) => (
              <Text key={h} maxFontSizeMultiplier={MAX_SCALE} style={styles.hour}>
                {`${String(h).padStart(2, '0')}:00`}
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
                  style={styles.cell}
                >
                  <View style={[styles.cellFace, dimmed(d, h) && styles.dim]} />
                </Pressable>
              ))}
              {selected?.date === d ? (
                <View pointerEvents="none" style={[styles.block, styles.selected, { top: selected.hour * ROW + 1.5, height: Math.min(selected.hours, 24 - selected.hour) * ROW - 3 }]}>
                  <Text maxFontSizeMultiplier={MAX_SCALE} style={styles.blockName}>선택</Text>
                </View>
              ) : null}
              {piecesOf(confirmed, d).map(({ item, top, height }) => (
                <View
                  key={item.reservationId}
                  pointerEvents="none"
                  style={[styles.block, item.kind === 'BLOCK' ? styles.blocked : styles.taken, item.mine && styles.mine, { top: top + 1.5, height: height - 3 }]}
                >
                  <BlockText item={item} height={height} tint={item.kind === 'BLOCK' ? color.subStrong : item.mine ? color.onPrimary : color.sub} />
                </View>
              ))}
              {piecesOf(pending, d).map(({ item, top, height }) => (
                <View key={item.reservationId} pointerEvents="none" style={[styles.block, styles.pending, item.mine && styles.myPending, { top: top + 1.5, height: height - 3 }]}>
                  <BlockText item={item} height={height} tint={item.mine ? color.text : color.sub} />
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
  headRow: { flexDirection: 'row', paddingBottom: space.sm },
  head: { ...type.tiny, flex: 1, textAlign: 'center', color: color.sub },
  todayHead: { color: color.able },
  hourCol: { width: 38 },
  hour: { ...type.meta, height: ROW, color: color.sub, paddingTop: 4 },
  col: { flex: 1, position: 'relative' },
  cell: { height: ROW, padding: 1.5 },
  cellFace: { flex: 1, borderRadius: radius.sm, borderWidth: 1, borderColor: color.lineStrong },
  dim: { backgroundColor: color.surface, borderColor: color.surface },
  block: { position: 'absolute', left: 1.5, right: 1.5, borderRadius: radius.sm, alignItems: 'center', justifyContent: 'center', overflow: 'hidden' },
  taken: { backgroundColor: color.fillStrong },
  mine: { backgroundColor: color.primary },
  blocked: { backgroundColor: color.photo },
  selected: { backgroundColor: color.bg, borderWidth: 1.5, borderColor: color.accent },
  blockName: { ...type.gridName, textAlign: 'center' },
  pending: { backgroundColor: color.bg, borderWidth: 1, borderColor: color.faint },
  myPending: { borderWidth: 1.5, borderColor: color.text },
});
