import { router, useFocusEffect } from 'expo-router';
import { useCallback, useState, type ReactNode } from 'react';
import { Pressable, ScrollView, View } from 'react-native';
import { messageOf } from '../api/errors';
import { myPermissions, useClub } from '../club/api';
import { useResources, useTimetable, type Reservation } from './api';
import { STATUSES, personName } from './codes';
import {
  addDays,
  dayLabel,
  daysLabel,
  deviceIsNotSeoul,
  isDate,
  isPast,
  mondayOf,
  overlaps,
  rangeLabel,
  slotRange,
  timeLabel,
  toIso,
  todaySeoul,
} from './seoul';
import { hoursLabel } from './recurrence';
import { WeekGrid } from './WeekGrid';
import { Button, Chip, Empty, ErrorText, Header, HeaderAction, IconButton, Loading, Note, Row, Screen, Section, Sheet, Text, goBackOr } from '../ui/kit';
import { color, space, type } from '../ui/tokens';

type Slot = { date: string; hour: number };

/** S-35 연습 공간 시간표 (주간 격자, 서울 시각). 빈 칸을 누르면 고르고 몇 시간 쓸지 정한다. 예약이 있는 칸은 시트 */
export function Timetable({ clubId, resourceId: firstId, date: firstDate }: { clubId: string; resourceId: string; date?: string }) {
  const [resourceId, setResourceId] = useState(firstId);
  const [date, setDate] = useState(firstDate);
  const [today, setToday] = useState(todaySeoul());
  const monday = mondayOf(isDate(date) ? date : today);
  const club = useClub(clubId);
  const resources = useResources(clubId);
  const table = useTimetable(clubId, resourceId, monday, addDays(monday, 6));
  const [hours, setHours] = useState(1);
  /** 예약하려고 고른 빈 칸 */
  const [picked, setPicked] = useState<Slot | null>(null);
  /** 시트로 보는 칸 (예약이 있거나 예약할 수 없는 칸) */
  const [slot, setSlot] = useState<Slot | null>(null);

  // 돌아올 때마다 다시 읽고 오늘도 다시 구한다 (켜 둔 채 자정이 지나도 지난 칸이 맞게)
  const { refetch } = table;
  useFocusEffect(
    useCallback(() => {
      setToday(todaySeoul());
      setPicked(null);
      void refetch();
    }, [refetch]),
  );

  if (club.isPending || resources.isPending) return <Loading />;
  const resource = resources.data?.items?.find((r) => r.resourceId === resourceId);
  const perms = myPermissions(club.data);
  const approver = perms.has('RESERVATION_APPROVE');
  const lastDay = resource && !approver ? addDays(today, resource.bookingWindowDays) : undefined;
  const dimmed = (d: string, h: number) => isPast(d, h) || (!!lastDay && d > lastDay);
  const items = table.data?.items ?? [];

  if (!resource) {
    return (
      <Screen>
        <Header title="연습실 시간표" />
        <ErrorText>{resources.error ? messageOf(resources.error) : undefined}</ErrorText>
        {resources.data ? <Empty title="볼 수 없는 공간이에요" /> : null}
      </Screen>
    );
  }

  const canCreate = perms.has('RESERVATION_CREATE');
  // 비어 있고 예약할 수 있는 칸은 바로 고르고, 나머지는 시트로 이유 · 예약을 보인다
  const press = (d: string, h: number) => {
    const [from, to] = slotRange(d, h);
    const free = !dimmed(d, h) && !items.some((r) => overlaps(r.startsAt, r.endsAt, from, to));
    if (free && (canCreate || approver)) {
      setPicked((p) => (p?.date === d && p.hour === h ? null : { date: d, hour: h }));
      setHours(1);
    } else {
      setPicked(null);
      setSlot({ date: d, hour: h });
    }
  };
  const goWeek = (to: string) => {
    setPicked(null);
    setDate(to);
  };
  // 고른 칸부터 이어서 쓸 수 있는 시간 (다음 예약 앞까지, 공간의 1회 최대 안에서)
  const longest = approver ? 24 : Math.min(resource.maxHours ?? 24, 24);
  const free = (length: number) => {
    if (!picked) return false;
    const [from] = slotRange(picked.date, picked.hour);
    return !items.some((r) => overlaps(r.startsAt, r.endsAt, from, from + length * 3600_000));
  };
  const lengths: number[] = [];
  for (let n = 1; n <= longest && free(n); n++) lengths.push(n);
  const time = picked ? `${hoursLabel(picked.hour, picked.hour + 1).slice(0, 5)}–${timeLabel(toIso(picked.date, picked.hour + hours))}` : '';
  const week = monday === mondayOf(today) ? '' : monday === addDays(mondayOf(today), 7) ? '다음 주, ' : '';
  const spaces = resources.data?.items ?? [];

  return (
    <Screen
      footer={
        !canCreate && !approver ? (
          <Note>예약 권한이 없어 볼 수만 있어요.</Note>
        ) : picked ? (
          <>
            {approver ? <Button variant="plain" label="이 시간 차단하기" onPress={() => router.push(`/clubs/${clubId}/reservations/spaces/${resourceId}/block?date=${picked.date}&hour=${picked.hour}`)} /> : null}
            {canCreate ? <Button label={`${time} 예약 신청하기`} onPress={() => router.push(`/clubs/${clubId}/reservations/new?resourceId=${resourceId}&date=${picked.date}&hour=${picked.hour}&hours=${hours}`)} /> : null}
          </>
        ) : (
          <Note>빈 시간을 누르면 예약할 수 있어요.</Note>
        )
      }
    >
      <Header title="연습실 시간표" onBack={() => goBackOr(`/club?clubId=${clubId}`)} right={<HeaderAction label="내 예약" onPress={() => router.push(`/clubs/${clubId}/reservations/mine`)} />} />
      {spaces.length > 1 ? (
        <Chips>
          {spaces.map((r) => (
            <Chip
              key={r.resourceId}
              label={r.name}
              on={r.resourceId === resourceId}
              onPress={() => {
                setPicked(null);
                setResourceId(r.resourceId);
              }}
            />
          ))}
        </Chips>
      ) : null}
      <View style={{ flexDirection: 'row', alignItems: 'center' }}>
        <Pressable accessibilityRole="button" accessibilityHint="이번 주로" style={{ flex: 1 }} onPress={() => goWeek(today)}>
          <Text style={type.section} numberOfLines={1}>{`${week}${daysLabel(monday, addDays(monday, 6))}${spaces.length > 1 ? '' : `, ${resource.name}`}`}</Text>
        </Pressable>
        <IconButton quiet icon="back" name="지난주" onPress={() => goWeek(addDays(monday, -7))} />
        <IconButton quiet icon="next" name="다음 주" onPress={() => goWeek(addDays(monday, 7))} />
      </View>
      {resource.notice ? <Note>{resource.notice}</Note> : null}
      {deviceIsNotSeoul() ? <Note>시각은 모두 서울 기준이에요</Note> : null}
      <ErrorText>{table.error ? messageOf(table.error) : undefined}</ErrorText>
      <WeekGrid monday={monday} items={items} dimmed={dimmed} selected={picked && { ...picked, hours }} onPressSlot={press} />
      {picked ? (
        <View>
          <Section title="몇 시간 쓸까요?" right={<Text style={[type.rowSub, { color: color.sub }]}>{`${hoursLabel(picked.hour, picked.hour + 1).slice(0, 5)} 시작`}</Text>} />
          <Chips>
            {lengths.map((n) => (
              <Chip key={n} label={`${n}시간`} on={n === hours} onPress={() => setHours(n)} />
            ))}
          </Chips>
        </View>
      ) : (
        <Legend />
      )}
      <SlotSheet
        slot={slot}
        items={items}
        clubId={clubId}
        resourceId={resourceId}
        canCreate={canCreate}
        canBlock={approver && !!slot && !isPast(slot.date, slot.hour)}
        dimmed={slot ? dimmed(slot.date, slot.hour) : false}
        onClose={() => setSlot(null)}
      />
    </Screen>
  );
}

function Chips({ children }: { children: ReactNode }) {
  return (
    <ScrollView horizontal showsHorizontalScrollIndicator={false} style={{ flexGrow: 0, flexShrink: 0 }} contentContainerStyle={{ gap: space.sm }}>
      {children}
    </ScrollView>
  );
}

const LEGEND = [
  { label: '내 예약', look: { backgroundColor: color.primary } },
  { label: '다른 예약', look: { backgroundColor: color.fillStrong } },
  { label: '승인 대기', look: { backgroundColor: color.bg, borderWidth: 1, borderColor: color.outline } },
  { label: '차단', look: { backgroundColor: color.fill } },
];

function Legend() {
  return (
    <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: space.md }}>
      {LEGEND.map((l) => (
        <View key={l.label} style={{ flexDirection: 'row', alignItems: 'center', gap: space.xs }}>
          <View style={[{ width: 12, height: 12, borderRadius: 4 }, l.look]} />
          <Text style={[type.tinySub, { color: color.sub }]}>{l.label}</Text>
        </View>
      ))}
    </View>
  );
}

/** 칸 하나: 그 칸에 걸친 예약(내 것 먼저) + '이 시간 신청' · (승인 권한자) '이 시간 차단하기' */
function SlotSheet({
  slot,
  items,
  clubId,
  resourceId,
  canCreate,
  canBlock,
  dimmed,
  onClose,
}: {
  slot: Slot | null;
  items: Reservation[];
  clubId: string;
  resourceId: string;
  canCreate: boolean;
  canBlock: boolean;
  dimmed: boolean;
  onClose: () => void;
}) {
  if (!slot) return null;
  const [from, to] = slotRange(slot.date, slot.hour);
  const here = items
    .filter((r) => overlaps(r.startsAt, r.endsAt, from, to))
    .sort((a, b) => Number(b.mine) - Number(a.mine) || (a.status === 'CONFIRMED' ? -1 : 1));
  const taken = here.some((r) => r.status === 'CONFIRMED');
  const go = (path: string) => {
    onClose();
    router.push(path as never);
  };

  return (
    <Sheet title={`${dayLabel(slot.date)} ${hoursLabel(slot.hour, slot.hour + 1)}`} onClose={onClose}>
      <ScrollView style={{ maxHeight: 280, flexGrow: 0 }}>
        {here.map((r) => (
          <Row
            key={r.reservationId}
            title={r.kind === 'BLOCK' ? `차단된 시간${r.memo ? `, ${r.memo}` : ''}` : r.memo || (r.mine ? '내 예약' : `${r.owner ? personName(r.owner) : ''} 예약`)}
            sub={[
              rangeLabel(r.startsAt, r.endsAt),
              r.kind === 'BLOCK' ? undefined : r.mine ? '내 예약' : r.owner && personName(r.owner),
              r.kind === 'BLOCK' ? undefined : STATUSES[r.status],
              r.recurrenceId ? '정기' : undefined,
            ]
              .filter(Boolean)
              .join(', ')}
            onPress={() => go(`/clubs/${clubId}/reservations/${r.reservationId}`)}
          />
        ))}
        {here.length === 0 ? <Note>비어 있어요</Note> : null}
      </ScrollView>
      {!canCreate ? (
        <Note>예약 권한이 없어요</Note>
      ) : dimmed ? (
        <Note>지난 시간이거나 아직 예약할 수 없는 날이에요</Note>
      ) : taken ? null : (
        <Button label="예약 신청하기" onPress={() => go(`/clubs/${clubId}/reservations/new?resourceId=${resourceId}&date=${slot.date}&hour=${slot.hour}`)} />
      )}
      {canBlock ? (
        <Button variant="secondary" label="이 시간 차단하기" onPress={() => go(`/clubs/${clubId}/reservations/spaces/${resourceId}/block?date=${slot.date}&hour=${slot.hour}`)} />
      ) : null}
      <Button variant="plain" label="닫기" onPress={onClose} />
    </Sheet>
  );
}
