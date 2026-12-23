import { router, useFocusEffect, useLocalSearchParams } from 'expo-router';
import { useCallback, useState } from 'react';
import { Pressable, ScrollView, View } from 'react-native';
import { messageOf } from '../../../../../../api/errors';
import { myPermissions, useClub } from '../../../../../../club/api';
import { useResources, useTimetable, type Reservation } from '../../../../../../reservation/api';
import { STATUSES } from '../../../../../../reservation/codes';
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
  todaySeoul,
} from '../../../../../../reservation/seoul';
import { hoursLabel } from '../../../../../../reservation/recurrence';
import { WeekGrid } from '../../../../../../reservation/WeekGrid';
import { Button, Empty, ErrorText, Header, HeaderAction, Icon, Loading, Row, Screen, Sheet, Sub, Text } from '../../../../../../ui/kit';
import { color, size, type } from '../../../../../../ui/tokens';

/** S-35 연습 공간 시간표 (주간 격자, 서울 시각). 빈 칸을 누르면 골라지고 아래 '예약 신청', 예약이 있는 칸은 시트 */
export default function Timetable() {
  const { clubId, resourceId, date } = useLocalSearchParams<{ clubId: string; resourceId: string; date?: string }>();
  const [today, setToday] = useState(todaySeoul());
  const monday = mondayOf(isDate(date) ? date : today);
  const club = useClub(clubId);
  const resources = useResources(clubId);
  const table = useTimetable(clubId, resourceId, monday, addDays(monday, 6));
  /** 예약하려고 고른 빈 칸 */
  const [picked, setPicked] = useState<{ date: string; hour: number } | null>(null);
  /** 시트로 보는 칸 (예약이 있거나 예약할 수 없는 칸) */
  const [slot, setSlot] = useState<{ date: string; hour: number } | null>(null);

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
        {resources.data ? <Empty>볼 수 없는 공간이에요</Empty> : null}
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
    } else {
      setPicked(null);
      setSlot({ date: d, hour: h });
    }
  };
  const goWeek = (to: string) => {
    setPicked(null);
    router.setParams({ date: to });
  };
  const at = picked ? `date=${picked.date}&hour=${picked.hour}` : '';

  return (
    <Screen
      footer={
        canCreate || approver ? (
          <>
            <Text style={[type.rowSub, { color: color.sub }]}>
              {picked
                ? `${dayLabel(picked.date)} ${hoursLabel(picked.hour, picked.hour + 1)} 선택됨, ${resource.approvalMode === 'AUTO' || approver ? '신청하면 바로 확정돼요.' : '승인 후 확정돼요.'}`
                : '빈 시간을 누르면 예약할 수 있어요.'}
            </Text>
            {canCreate ? <Button label="예약 신청" disabled={!picked} onPress={() => router.push(`/clubs/${clubId}/reservations/new?resourceId=${resourceId}&${at}`)} /> : null}
            {approver && picked ? <Button variant="secondary" label="이 시간 막기" onPress={() => router.push(`/clubs/${clubId}/reservations/spaces/${resourceId}/block?${at}`)} /> : null}
          </>
        ) : (
          <Text style={[type.rowSub, { color: color.sub }]}>예약 권한이 없어요.</Text>
        )
      }
    >
      <Header title="연습실 시간표" right={<HeaderAction label="내 예약" onPress={() => router.dismissTo(`/clubs/${clubId}/reservations`)} />} />
      <View style={{ flexDirection: 'row', alignItems: 'center' }}>
        <Pressable accessibilityRole="button" accessibilityHint="이번 주로" style={{ flex: 1 }} onPress={() => goWeek(today)}>
          <Text style={type.section} numberOfLines={1}>{`${daysLabel(monday, addDays(monday, 6))}, ${resource.name}`}</Text>
        </Pressable>
        <WeekButton label="지난주" icon="back" onPress={() => goWeek(addDays(monday, -7))} />
        <WeekButton label="다음 주" icon="next" onPress={() => goWeek(addDays(monday, 7))} />
      </View>
      {resource.notice ? <Text style={[type.rowSub, { color: color.sub }]}>{resource.notice}</Text> : null}
      {deviceIsNotSeoul() ? <Sub>시각은 모두 서울 기준이에요</Sub> : null}
      <ErrorText>{table.error ? messageOf(table.error) : undefined}</ErrorText>
      <WeekGrid monday={monday} items={items} dimmed={dimmed} selected={picked} onPressSlot={press} />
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

function WeekButton({ label, icon, onPress }: { label: string; icon: 'back' | 'next'; onPress: () => void }) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={label}
      onPress={onPress}
      style={{ width: 36, height: size.touch, alignItems: 'center', justifyContent: 'center' }}
    >
      <Icon name={icon} size={size.iconSm} color={color.faint} />
    </Pressable>
  );
}

/** 칸 하나: 그 칸에 걸친 예약(내 것 먼저) + '이 시간 신청' · (승인 권한자) '이 시간 막기' */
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
  slot: { date: string; hour: number } | null;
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
            title={r.kind === 'BLOCK' ? `막힌 시간${r.memo ? `, ${r.memo}` : ''}` : r.memo || (r.mine ? '내 예약' : `${r.owner?.nickname ?? ''} 예약`)}
            sub={[
              rangeLabel(r.startsAt, r.endsAt),
              r.kind === 'BLOCK' ? undefined : r.mine ? '내 예약' : r.owner?.nickname,
              r.kind === 'BLOCK' ? undefined : STATUSES[r.status],
              r.recurrenceId ? '정기' : undefined,
            ]
              .filter(Boolean)
              .join(', ')}
            onPress={() => go(`/clubs/${clubId}/reservations/${r.reservationId}`)}
          />
        ))}
        {here.length === 0 ? <Sub>비어 있어요</Sub> : null}
      </ScrollView>
      {!canCreate ? (
        <Sub>예약 권한이 없어요</Sub>
      ) : dimmed ? (
        <Sub>지난 시간이거나 아직 예약할 수 없는 날이에요</Sub>
      ) : taken ? null : (
        <Button label="예약 신청" onPress={() => go(`/clubs/${clubId}/reservations/new?resourceId=${resourceId}&date=${slot.date}&hour=${slot.hour}`)} />
      )}
      {canBlock ? (
        <Button variant="secondary" label="이 시간 막기" onPress={() => go(`/clubs/${clubId}/reservations/spaces/${resourceId}/block?date=${slot.date}&hour=${slot.hour}`)} />
      ) : null}
      <Button variant="plain" label="닫기" onPress={onClose} />
    </Sheet>
  );
}
