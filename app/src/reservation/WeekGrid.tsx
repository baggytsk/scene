import { useEffect, useRef } from 'react';
import { Pressable, ScrollView, StyleSheet, Text, View, type ScrollViewInstance } from 'react-native';
import { colors } from '../ui/kit';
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
 * 시간표 주간 격자 7열 (S-35). 한 예약은 여러 시간이어도 블록 하나, 남의 대기는 칸 오른쪽 가는 줄 · 내 대기는 점선 블록,
 * 차단은 빗금 대신 회색 + '막힘', 내 예약은 굵은 테두리, 오늘 열은 옅게. 칸을 누르면 onPressSlot
 */
export function WeekGrid({
  monday,
  items,
  dimmed,
  onPressSlot,
}: {
  monday: string;
  items: Reservation[];
  dimmed: (date: string, hour: number) => boolean;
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
            <View key={d} style={[styles.col, d === today && styles.today]}>
              {HOURS.map((h) => (
                <Pressable
                  key={h}
                  accessibilityRole="button"
                  accessibilityLabel={`${dayLabel(d)} ${h}시`}
                  onPress={() => onPressSlot(d, h)}
                  style={[styles.cell, dimmed(d, h) && styles.dim]}
                />
              ))}
              {piecesOf(confirmed, d).map(({ item, top, height }) => (
                <View
                  key={item.reservationId}
                  pointerEvents="none"
                  style={[styles.block, item.kind === 'BLOCK' ? styles.blocked : styles.taken, item.mine && styles.mine, { top, height: height - 2 }]}
                >
                  <Text style={styles.blockText} numberOfLines={2}>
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
  headRow: { flexDirection: 'row', paddingBottom: 4, borderBottomWidth: 1, borderBottomColor: colors.line },
  head: { flex: 1, textAlign: 'center', fontSize: 11, color: colors.sub },
  todayHead: { color: colors.text, fontWeight: '700' },
  hourCol: { width: 24 },
  hour: { height: ROW, fontSize: 10, color: colors.sub, paddingTop: 1 },
  col: { flex: 1, borderLeftWidth: 1, borderLeftColor: colors.line, position: 'relative' },
  today: { backgroundColor: '#F4F4F4' },
  cell: { height: ROW, borderBottomWidth: 1, borderBottomColor: colors.line },
  dim: { backgroundColor: 'rgba(0,0,0,0.05)' },
  block: { position: 'absolute', left: 1, right: 4, borderRadius: 4, paddingHorizontal: 2, paddingTop: 1, overflow: 'hidden' },
  taken: { backgroundColor: '#DADADA' },
  blocked: { backgroundColor: '#EFEFEF', borderWidth: 1, borderColor: '#BDBDBD', borderStyle: 'dashed' },
  mine: { borderWidth: 2, borderColor: colors.text },
  blockText: { fontSize: 10, lineHeight: 12, color: colors.text },
  pending: { position: 'absolute', right: 1, width: 4, borderRadius: 2, backgroundColor: '#8A8A8A' },
  myPending: { backgroundColor: colors.bg, borderWidth: 1.5, borderColor: colors.text, borderStyle: 'dashed' },
});
