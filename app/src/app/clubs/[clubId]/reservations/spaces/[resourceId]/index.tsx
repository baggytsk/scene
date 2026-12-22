import { router, useFocusEffect, useLocalSearchParams } from 'expo-router';
import { useCallback, useState } from 'react';
import { Modal, Pressable, ScrollView, StyleSheet, View } from 'react-native';
import { messageOf } from '../../../../../../api/errors';
import { myPermissions, useClub } from '../../../../../../club/api';
import { useResources, useTimetable, type Reservation } from '../../../../../../reservation/api';
import { STATUSES } from '../../../../../../reservation/codes';
import {
  addDays,
  dayLabel,
  deviceIsNotSeoul,
  isDate,
  isPast,
  mondayOf,
  overlaps,
  rangeLabel,
  slotRange,
  todaySeoul,
} from '../../../../../../reservation/seoul';
import { WeekGrid } from '../../../../../../reservation/WeekGrid';
import { Button, Empty, ErrorText, Header, Icon, Loading, Row, Screen, Sub, Text } from '../../../../../../ui/kit';
import { color, radius, size, space, type } from '../../../../../../ui/tokens';

/** S-35 연습 공간 시간표 (주간 격자, 서울 시각). 칸을 누르면 그 칸의 예약과 '이 시간 신청' */
export default function Timetable() {
  const { clubId, resourceId, date } = useLocalSearchParams<{ clubId: string; resourceId: string; date?: string }>();
  const [today, setToday] = useState(todaySeoul());
  const monday = mondayOf(isDate(date) ? date : today);
  const club = useClub(clubId);
  const resources = useResources(clubId);
  const table = useTimetable(clubId, resourceId, monday, addDays(monday, 6));
  const [slot, setSlot] = useState<{ date: string; hour: number } | null>(null);

  // 돌아올 때마다 다시 읽고 오늘도 다시 구한다 (켜 둔 채 자정이 지나도 지난 칸이 맞게)
  const { refetch } = table;
  useFocusEffect(
    useCallback(() => {
      setToday(todaySeoul());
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
        <Header title="시간표" />
        <ErrorText>{resources.error ? messageOf(resources.error) : undefined}</ErrorText>
        {resources.data ? <Empty>볼 수 없는 공간이에요</Empty> : null}
      </Screen>
    );
  }

  const rules = [
    resource.approvalMode === 'AUTO' ? '바로 확정' : '승인 필요',
    resource.maxHours ? `1회 최대 ${resource.maxHours}시간` : null,
    `${resource.bookingWindowDays}일 뒤까지`,
    resource.capacity ? `정원 ${resource.capacity}명` : null,
  ].filter(Boolean);

  return (
    <Screen>
      <Header title={resource.name} />
      <Sub>{rules.join(' · ')}</Sub>
      {resource.notice ? <Text style={type.label}>{resource.notice}</Text> : null}
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.xs }}>
        <Pressable accessibilityRole="button" accessibilityHint="이번 주로" style={{ flex: 1 }} onPress={() => router.setParams({ date: today })}>
          <Text style={type.section}>{`${dayLabel(monday)} ~ ${dayLabel(addDays(monday, 6))}`}</Text>
        </Pressable>
        <WeekButton label="지난주" icon="back" onPress={() => router.setParams({ date: addDays(monday, -7) })} />
        <WeekButton label="다음 주" icon="next" onPress={() => router.setParams({ date: addDays(monday, 7) })} />
      </View>
      {deviceIsNotSeoul() ? <Sub>시각은 모두 서울 기준이에요</Sub> : null}
      <ErrorText>{table.error ? messageOf(table.error) : undefined}</ErrorText>
      <WeekGrid monday={monday} items={items} dimmed={dimmed} selected={slot} onPressSlot={(d, h) => setSlot({ date: d, hour: h })} />
      <SlotSheet
        slot={slot}
        items={items}
        clubId={clubId}
        resourceId={resourceId}
        canCreate={perms.has('RESERVATION_CREATE')}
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
      style={{ width: size.touch, height: size.touch, alignItems: 'center', justifyContent: 'center' }}
    >
      <Icon name={icon} size={size.iconSm} color={color.sub} />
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
    <Modal transparent visible animationType="fade" onRequestClose={onClose}>
      <View style={{ flex: 1, justifyContent: 'flex-end' }}>
        {/* 배경을 누르면 닫힘. 시트는 배경 위의 따로 된 층 */}
        <Pressable style={[StyleSheet.absoluteFill, { backgroundColor: color.scrim }]} onPress={onClose} />
        <View
          style={{
            backgroundColor: color.bg,
            padding: space.page,
            paddingBottom: space.xxl,
            gap: space.sm,
            borderTopLeftRadius: radius.xl,
            borderTopRightRadius: radius.xl,
            maxWidth: 480,
            width: '100%',
            alignSelf: 'center',
          }}
        >
          <Text style={type.section}>{`${dayLabel(slot.date)} ${slot.hour}:00`}</Text>
          <ScrollView style={{ maxHeight: 280 }}>
            {here.map((r) => (
              <Row
                key={r.reservationId}
                title={
                  r.kind === 'BLOCK'
                    ? `막힌 시간${r.memo ? ` · ${r.memo}` : ''}`
                    : `${r.mine ? '내 예약' : (r.owner?.nickname ?? '')} · ${STATUSES[r.status]}${r.recurrenceId ? ' · 정기' : ''}`
                }
                sub={`${rangeLabel(r.startsAt, r.endsAt)}${r.kind !== 'BLOCK' && r.memo ? ` · ${r.memo}` : ''}`}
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
            <Button
              label="이 시간 신청"
              onPress={() => go(`/clubs/${clubId}/reservations/new?resourceId=${resourceId}&date=${slot.date}&hour=${slot.hour}`)}
            />
          )}
          {canBlock ? (
            <Button
              variant="plain"
              label="이 시간 막기"
              onPress={() => go(`/clubs/${clubId}/reservations/spaces/${resourceId}/block?date=${slot.date}&hour=${slot.hour}`)}
            />
          ) : null}
          <Button variant="plain" label="닫기" onPress={onClose} />
        </View>
      </View>
    </Modal>
  );
}
