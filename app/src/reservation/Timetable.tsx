import { router, useFocusEffect } from 'expo-router';
import { useCallback, useState, type ReactNode } from 'react';
import { Pressable, ScrollView, View, useWindowDimensions } from 'react-native';
import { isWeb } from '../auth/tokens'; 
import { messageOf } from '../api/errors';
import { myPermissions, useClub } from '../club/api';
import { usePendingReservations, useResources, useTimetable, useTodayReservations, type Reservation } from './api';
import { STATUSES, maintenanceState, maintenanceText, personName, takenBy } from './codes';
import { FreeSlots } from './FreeSlots';
import { openRun, openText } from './hours';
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
  seoulDate,
  seoulHour,
  slotRange,
  toIso,
  todaySeoul,
} from './seoul';
import { HoursPicker, longestFrom } from './HoursPicker';
import { hoursLabel } from './recurrence';
import { WeekGrid } from './WeekGrid';
import { More, UnderTabs } from '../ui/blocks';
import { Button, Chip, Empty, ErrorText, Header, HeaderAction, IconButton, Loading, Note, Row, Screen, Sheet, SheetMenuRow, Text, goBackOr, useStacked } from '../ui/kit';
import { color, radius, size, space, type } from '../ui/tokens'; 

type Slot = { date: string; hour: number };

/** S-35 연습 공간 시간표 (주간 격자, 서울 시각). 빈 칸을 누르면 고르고 몇 시간 쓸지 정한다. 예약이 있는 칸은 시트 */
export function Timetable({ clubId, resourceId: firstId, date: firstDate }: { clubId: string; resourceId: string; date?: string }) {
  const [resourceId, setResourceId] = useState(firstId);
  const [date, setDate] = useState(firstDate);
  const [today, setToday] = useState(todaySeoul());
  const windowWidth = useWindowDimensions().width;
  const columns = isWeb && windowWidth > 1023;
  const stacked = useStacked(); 
  const monday = mondayOf(isDate(date) ? date : today);
  const club = useClub(clubId);
  const resources = useResources(clubId);
  const table = useTimetable(clubId, resourceId, monday, addDays(monday, 6));
  const todays = useTodayReservations(clubId).data?.items.length;
  const waiting = usePendingReservations(clubId, myPermissions(club.data).has('RESERVATION_APPROVE')).data?.items?.length ?? 0;
  const [menu, setMenu] = useState(false);
  const [hours, setHours] = useState(1);
  /** 예약하려고 고른 빈 칸 */
  const [picked, setPicked] = useState<Slot | null>(null);
  /** 시트로 보는 칸 (예약이 있거나 예약할 수 없는 칸) */
  const [slot, setSlot] = useState<Slot | null>(null);

  // 돌아올 때마다 다시 읽고 오늘도 다시 구한다 (켜 둔 채 자정이 지나도 지난 칸이 맞게)
  const { refetch } = table;
  const { refetch: refetchResources } = resources;
  useFocusEffect(
    useCallback(() => {
      setToday(todaySeoul());
      setPicked(null);
      void refetch();
      // 예약할 수 있는 마지막 날도 0시에 바뀐다
      void refetchResources();
    }, [refetch, refetchResources]),
  );

  if (club.isPending || resources.isPending) return <Loading />;
  const resource = resources.data?.items?.find((r) => r.resourceId === resourceId);
  const perms = myPermissions(club.data);
  const approver = perms.has('RESERVATION_APPROVE');
  const lastDay = resource && !approver ? (resource.bookableUntil ?? addDays(today, resource.bookingWindowDays - 1)) : undefined;
  // 승인하는 사람은 예약 가능 시간과 관계없이 잡는다
  const closed = (h: number) => !!resource && !approver && !openRun(resource, h);
  // 점검하는 동안에는 부원이 고를 수 없다. 까닭과 기간은 위 한 줄과 칸 시트에
  const paused = !approver && !!resource?.maintenance && Date.parse(resource.maintenance.startsAt) <= Date.now();
  const dimmed = (d: string, h: number) => paused || isPast(d, h) || (!!lastDay && d > lastDay) || closed(h);
  const items = table.data?.items ?? [];

  if (!resource) {
    return (
      <Screen>
        <Header title="연습실 예약" />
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
  const pickSpace = (id: string) => {
    setPicked(null);
    setResourceId(id);
  };
  const goWeek = (to: string) => {
    setPicked(null);
    setDate(to);
  };
  // 고른 칸부터 이어서 쓸 수 있는 시간 (다음 예약 앞까지, 공간의 최대 예약 시간 안에서)
  const limit = approver ? 24 : Math.min(resource.maxHours ?? 24, picked ? openRun(resource, picked.hour) : 24);
  const longest = picked ? longestFrom(items, picked.date, picked.hour, limit) : 0;
  const week = monday === mondayOf(today) ? '' : monday === addDays(mondayOf(today), 7) ? '다음 주, ' : '';
  const spaces = resources.data?.items ?? [];
  const toMine = () => router.push(`/clubs/${clubId}/reservations/mine`);

  return (
    <Screen
      footer={
        columns && !stacked && picked ? undefined : !canCreate && !approver ? (
          <Note>예약 권한이 없어 볼 수만 있어요.</Note>
        ) : picked ? (
          <>
            {approver ? <Button variant="plain" label="이 시간 차단하기" onPress={() => router.push(`/clubs/${clubId}/reservations/spaces/${resourceId}/block?date=${picked.date}&hour=${picked.hour}`)} /> : null}
            {canCreate ? <Button label="예약 신청하기" onPress={() => router.push(`/clubs/${clubId}/reservations/new?resourceId=${resourceId}&date=${picked.date}&hour=${picked.hour}&hours=${hours}`)} /> : null}
          </>
        ) : stacked ? undefined : paused ? (
          <Note>점검이 끝나면 예약할 수 있어요.</Note>
        ) : (
          <Note>빈 시간을 누르면 예약할 수 있어요.</Note>
        )
      }
    >
      <Header title="연습실 예약" onBack={() => goBackOr(`/club?clubId=${clubId}`)} right={
          <View style={{ flexDirection: 'row', alignItems: 'center' }}>
            {stacked ? <IconButton icon="list" name="내 예약" onPress={toMine} /> : <HeaderAction label="내 예약" onPress={toMine} />}
            {isWeb ? null : <IconButton icon="more" name="연습실 메뉴" onPress={() => setMenu(true)} />}
          </View>
        }
      />
      <Body scroll={stacked}>
        {spaces.length > 1 && !isWeb ? (
          <UnderTabs items={spaces.map((r) => ({ value: r.resourceId, label: r.maintenance ? `${r.name}, ${maintenanceState(r.maintenance)}` : r.name }))} value={resourceId} onChange={pickSpace} />
        ) : spaces.length > 1 ? (
          <Chips>
            {spaces.map((r) => (
              <Chip
                key={r.resourceId}
                label={r.maintenance ? `${r.name}, ${maintenanceState(r.maintenance)}` : r.name}
                on={r.resourceId === resourceId}
                onPress={() => pickSpace(r.resourceId)}
              />
            ))}
          </Chips>
        ) : null}
        <View style={{ flexDirection: 'row', alignItems: 'center' }}>
          <Pressable accessibilityRole="button" accessibilityHint="이번 주로" style={{ flex: 1, minHeight: size.touch, justifyContent: 'center' }} onPress={() => goWeek(today)}>
            <Text style={type.section} numberOfLines={stacked ? 3 : 1}>{`${week}${daysLabel(monday, addDays(monday, 6))}${spaces.length > 1 ? '' : `, ${resource.name}`}`}</Text>
          </Pressable>
          <IconButton quiet icon="back" name="지난주" onPress={() => goWeek(addDays(monday, -7))} />
          <IconButton quiet icon="next" name="다음 주" onPress={() => goWeek(addDays(monday, 7))} />
        </View>
        {isWeb ? <View style={{ flexDirection: 'row', flexWrap: 'wrap', columnGap: space.lg, rowGap: space.sm }}>
          {waiting ? <More label={`승인 대기 ${waiting}건`} onPress={() => router.push(`/clubs/${clubId}/reservations/requests`)} /> : null}
          {todays === undefined ? null : <More label={todays ? `오늘 전체 ${todays}건` : '오늘 전체 예약'} onPress={() => router.push(`/clubs/${clubId}/reservations/today`)} />}
          {approver ? <More label="점검, 차단 관리" onPress={() => router.push(`/clubs/${clubId}/reservations/spaces/${resourceId}/closures`)} /> : null}
        </View> : null}
        {resource.maintenance ? <Note>{maintenanceText(resource.maintenance)}</Note> : null}
        {resource.notice && isWeb ? <Note>{resource.notice}</Note> : null}
        {deviceIsNotSeoul() ? <Note>시각은 모두 서울 기준이에요</Note> : null}
        <ErrorText>{table.error ? messageOf(table.error) : undefined}</ErrorText>
        <View style={columns && !stacked ? { flex: 1, flexDirection: 'row', alignItems: 'stretch', gap: space.xxl } : { flex: stacked ? undefined : 1, gap: space.md }}>
          <View style={stacked ? { height: 400 } : { flex: 1, minWidth: 0 }}>
            <WeekGrid monday={monday} items={items} dimmed={dimmed} selected={picked && { ...picked, hours }} onPressSlot={press} />
          </View>
          {picked ? (
            <View style={columns && !stacked ? { width: 300, flexShrink: 0, alignSelf: 'flex-start', position: 'sticky' as 'absolute', top: space.lg, borderWidth: 1, borderColor: color.lineStrong, borderRadius: radius.xl, padding: space.xl, gap: space.md } : undefined}>
              {columns && !stacked ? <Text style={type.section}>예약 신청</Text> : null}
              <HoursPicker date={picked.date} hour={picked.hour} hours={hours} limit={limit} longest={longest} note={!approver && limit < 24} onChange={setHours} />
              {columns && !stacked ? <Note>{resource.name}, {dayLabel(picked.date)} {hoursLabel(picked.hour, picked.hour + hours)}</Note> : null}
              {columns && !stacked && approver ? <Button variant="plain" label="이 시간 차단하기" onPress={() => router.push(`/clubs/${clubId}/reservations/spaces/${resourceId}/block?date=${picked.date}&hour=${picked.hour}`)} /> : null}
              {columns && !stacked && canCreate ? <Button label="예약 신청하기" onPress={() => router.push(`/clubs/${clubId}/reservations/new?resourceId=${resourceId}&date=${picked.date}&hour=${picked.hour}&hours=${hours}`)} /> : null}
            </View>
          ) : isWeb ? (
            <Legend />
          ) : null}
        </View> 
      </Body>
      {menu ? (
        <Sheet title={resource.name} message={resource.notice || undefined} onClose={() => setMenu(false)}>
          <View>
            {[
              ...(approver ? [{ label: '승인 대기', value: waiting ? `${waiting}건` : undefined, path: 'requests' }] : []),
              { label: '오늘 전체 예약', value: todays ? `${todays}건` : undefined, path: 'today' },
              ...(approver ? [{ label: '점검, 차단 관리', value: undefined, path: `spaces/${resourceId}/closures` }] : []),
            ].map((m) => (
              <SheetMenuRow
                key={m.path}
                label={m.label}
                value={m.value}
                icon="next"
                onPress={() => {
                  setMenu(false);
                  router.push(`/clubs/${clubId}/reservations/${m.path}` as '/clubs');
                }}
              />
            ))}
            <SheetMenuRow last label="닫기" onPress={() => setMenu(false)} />
          </View>
        </Sheet>
      ) : null}
      <SlotSheet
        slot={slot}
        items={items}
        clubId={clubId}
        resourceId={resourceId}
        canCreate={canCreate}
        canBlock={approver && !!slot && !isPast(slot.date, slot.hour)}
        dimmed={slot ? dimmed(slot.date, slot.hour) : false}
        paused={paused && resource.maintenance ? maintenanceText(resource.maintenance) : undefined}
        openHours={slot && closed(slot.hour) ? openText(resource) : undefined}
        onClose={() => setSlot(null)}
      />
    </Screen>
  );
}

/** 글자를 많이 키우면 시간표 자리가 남지 않는다: 화면을 통째로 스크롤한다 */
function Body({ scroll, children }: { scroll: boolean; children: ReactNode }) {
  if (!scroll) return children;
  return (
    <ScrollView nestedScrollEnabled style={{ flex: 1 }} contentContainerStyle={{ gap: space.lg, paddingBottom: space.lg }}>
      {children}
    </ScrollView>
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
  { label: '승인 대기', look: { backgroundColor: color.bg, borderWidth: 1, borderColor: color.faint } },
  { label: '차단', look: { backgroundColor: color.photo } },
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
  paused,
  openHours,
  onClose,
}: {
  slot: Slot | null;
  items: Reservation[];
  clubId: string;
  resourceId: string;
  canCreate: boolean;
  canBlock: boolean;
  dimmed: boolean;
  /** 점검 중이면 까닭과 기간 */
  paused?: string;
  /** 예약 가능 시간 밖이면 그 시간 */
  openHours?: string;
  onClose: () => void;
}) {
  if (!slot) return null;
  const [from, to] = slotRange(slot.date, slot.hour);
  const here = items
    .filter((r) => overlaps(r.startsAt, r.endsAt, from, to))
    .sort((a, b) => Number(b.mine) - Number(a.mine) || (a.status === 'CONFIRMED' ? -1 : 1));
  const taken = here.some((r) => r.status === 'CONFIRMED');
  // 날짜는 시트 제목에 있으니 빼서, 한 줄에 상태까지 다 보이게 한다. 전날 시작한 예약만 날짜를 남긴다
  const day = `${dayLabel(slot.date)} `;
  const when = (r: Reservation) => {
    const range = rangeLabel(r.startsAt, r.endsAt);
    return range.startsWith(day) ? range.slice(day.length) : range;
  };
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
            title={r.kind === 'BLOCK' ? takenBy(r) : r.memo || (r.mine ? '내 예약' : `${r.owner ? personName(r.owner) : ''} 예약`)}
            sub={[
              when(r),
              r.kind === 'BLOCK' ? undefined : r.mine ? '내 예약' : r.owner && personName(r.owner),
              r.kind === 'BLOCK' ? undefined : STATUSES[r.status],
              r.recurrenceId ? '정기' : undefined,
              r.openToShare ? '함께 써도 괜찮아요' : undefined,
            ]
              .filter(Boolean)
              .join(', ')}
            onPress={() => go(`/clubs/${clubId}/reservations/${r.reservationId}`)}
          />
        ))}
        {here.length === 0 ? <Note>비어 있어요</Note> : null}
      </ScrollView>
      {!canCreate ? (
        <Note>예약 신청 권한이 없어요</Note>
      ) : paused ? (
        <Note>{`${paused}. 점검이 끝나면 예약할 수 있어요.`}</Note>
      ) : openHours ? (
        <Note>{`${openHours}에 예약할 수 있는 공간이에요`}</Note>
      ) : dimmed ? (
        <Note>지난 시간이거나 아직 예약할 수 없는 날이에요</Note>
      ) : null}
      {!canCreate ? null : taken && !isPast(slot.date, slot.hour) ? (
        <FreeSlots
          clubId={clubId}
          resourceId={resourceId}
          startsAt={toIso(slot.date, slot.hour)}
          hours={1}
          onPick={(s) => go(`/clubs/${clubId}/reservations/new?resourceId=${s.resourceId}&date=${seoulDate(s.startsAt)}&hour=${seoulHour(s.startsAt)}`)}
        />
      ) : dimmed ? null : (
        <Button label="예약 신청하기" onPress={() => go(`/clubs/${clubId}/reservations/new?resourceId=${resourceId}&date=${slot.date}&hour=${slot.hour}`)} />
      )}
      {canBlock ? (
        <Button variant="secondary" label="이 시간 차단하기" onPress={() => go(`/clubs/${clubId}/reservations/spaces/${resourceId}/block?date=${slot.date}&hour=${slot.hour}`)} />
      ) : null}
      <Button variant="plain" label="닫기" onPress={onClose} />
    </Sheet>
  );
}
