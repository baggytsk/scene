import { useState, type ReactNode } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf, occurrencesOf } from '../api/errors';
import { useMe } from '../auth/session';
import { useKnowsNewFields } from '../club/api';
import { MenuRow } from '../ui/blocks';
import { Badge, Button, ErrorText, Field, InfoRow, Note, PickRow, Row, SheetRow, Sub, Title } from '../ui/kit';
import { useConfirmLeave } from '../ui/leave';
import { space } from '../ui/tokens';
import type { Recurrence, Resource } from './api';
import { DateHourPicker, NumberStepper } from './DateHourPicker';
import { personName, takenBy } from './codes';
import { MemberPicker, type Person } from './MemberPicker';
import { endsOnOf, firstOccurrence, hoursLabel, lastEndsOn, maxWeeks, upcomingDates } from './recurrence';
import { addDays, monthDay, todaySeoul, weekdayName } from './seoul';

export type RecurrenceInput = {
  resourceId: string;
  name: string;
  weekday: number;
  startHour: number;
  endHour: number;
  startsOn: string;
  endsOn: string;
  ownerId?: string;
  participantIds?: string[];
  skipDates: string[];
};

const WEEKDAYS = [1, 2, 3, 4, 5, 6, 7].map((value) => ({ value, label: `${weekdayName(value)}요일` }));

type Overlap = ReturnType<typeof occurrencesOf>[number];

/**
 * 정기 예약 만들기 · 고치기 (S-47). 만들기는 첫 회차 + 몇 주, 고치기는 끝일을 날짜로.
 * 겹치는 확정 예약이 있는 날은 서버가 409로 알려 준다 → 보여 주고, 확인하면 그날은 빼고 보낸다
 */
export function RecurrenceForm({
  clubId,
  resources,
  current,
  busy,
  onSubmit,
  onDone,
  children,
}: {
  clubId: string;
  resources: Resource[];
  /** 고치기면 지금 값 */
  current?: Recurrence;
  busy: boolean;
  /** 실패하면 던진다 */
  onSubmit: (input: RecurrenceInput) => Promise<void>;
  /** 저장한 뒤 화면을 옮긴다 */
  onDone: () => void;
  /** 고치기 화면의 딸린 줄 (삭제 등) */
  children?: ReactNode;
}) {
  const editing = !!current;
  const [resourceId, setResourceId] = useState(current?.resourceId ?? resources[0]?.resourceId ?? '');
  const [name, setName] = useState(current?.name ?? '');
  const [day, setDay] = useState(current?.weekday ?? 1);
  const [startHour, setStartHour] = useState(current?.startHour ?? 19);
  const [endHour, setEndHour] = useState(current?.endHour ?? 21);
  const [weekOffset, setWeekOffset] = useState(0);
  const [weeks, setWeeks] = useState(12);
  const [endsOn, setEndsOn] = useState(current?.endsOn ?? '');
  const [owner, setOwner] = useState<Person | null>(current?.owner ?? null);
  const [people, setPeople] = useState<Person[]>(current?.participants ?? []);
  const [picking, setPicking] = useState<'owner' | 'people' | null>(null);
  const myId = useMe().data?.publicId ?? '';
  // 앞 서버는 정기 예약의 부원을 모른다 (고치기에 명단이 오지 않는다)
  const knowsNew = useKnowsNewFields(clubId);
  const withPeople = current ? !!current.participants : knowsNew;
  const [overlaps, setOverlaps] = useState<Overlap[]>([]);
  /** 이 요일 · 시각에서 지금까지 빼기로 확인한 날. 겹치는 날이 번갈아 나타나도 다시 묻지 않게 모아 보낸다 (서버는 지금 겹치는 날만 뺀다) */
  const [skipped, setSkipped] = useState<string[]>([]);
  const [error, setError] = useState<string>();

  // 만들기: 요일 · 시작 시를 바꾸면 첫 회차를 다시 구한다
  const startsOn = current?.startsOn ?? addDays(firstOccurrence(day, startHour), weekOffset * 7);
  const most = maxWeeks(startsOn);
  const count = Math.min(weeks, most);
  const finalEndsOn = editing ? endsOn : endsOnOf(startsOn, count);
  const minEndsOn = startsOn > todaySeoul() ? startsOn : todaySeoul();
  const rescheduled = editing && (day !== current.weekday || startHour !== current.startHour || endHour !== current.endHour);
  const left = editing ? upcomingDates(day, startHour, startsOn, endsOn) : [];
  const allOverlap = editing ? left.length > 0 && left.every((d) => overlaps.some((o) => o.date === d)) : overlaps.length >= count;
  // 겹치는 날을 확인하는 단계에서 뒤로 가면 적던 화면으로
  const leave = useConfirmLeave(false, overlaps.length ? () => setOverlaps([]) : undefined);
  const valid = !!resourceId && name.trim().length > 0 && endHour > startHour;

  const change = (fn: () => void) => {
    fn();
    setOverlaps([]);
    setSkipped([]);
    setError(undefined);
  };

  const submit = async (confirmed: string[]) => {
    const skipDates = [...new Set([...skipped, ...confirmed])];
    setSkipped(skipDates);
    setError(undefined);
    try {
      await onSubmit({
        resourceId,
        name: name.trim(),
        weekday: day,
        startHour,
        endHour,
        startsOn,
        endsOn: finalEndsOn,
        ownerId: owner?.userId,
        participantIds: withPeople ? people.map((p) => p.userId) : undefined,
        skipDates,
      });
      leave(onDone);
    } catch (e) {
      const found = occurrencesOf(e);
      setOverlaps(found);
      if (!found.length) setError(messageOf(e));
    }
  };

  if (overlaps.length) {
    const rest = count - overlaps.length;
    return (
      <View style={{ flex: 1, gap: space.md }}>
        <ScrollView style={{ flex: 1 }} contentContainerStyle={{ gap: space.lg, paddingBottom: space.lg }}>
          <View style={{ gap: space.sm }}>
            <Title>{allOverlap ? (editing ? '남은 날이 모두 겹쳐요' : '만들 수 있는 날이 없어요') : editing ? `쓸 수 없는 날이 ${overlaps.length}개 있어요` : `${count}회 중 ${rest}회를 만들 수 있어요`}</Title>
            <Sub>{allOverlap ? (editing ? '저장하면 남는 회차가 없어 저장할 수 없어요. 요일, 시각이나 끝일을 바꿔 주세요.' : '모든 날이 겹쳐요. 요일이나 시각을 바꿔 주세요.') : `겹치는 ${overlaps.length}회는 빼고 ${editing ? '저장해요' : '만들어요'}.`}</Sub>
          </View>
          <View>
            {overlaps.map((o) => (
              <Row key={o.date} title={`${monthDay(o.date)} ${hoursLabel(startHour, endHour)}`} subLines={2} sub={o.reservations.map(takenBy).join(' / ')} right={<Badge label="제외" />} />
            ))}
          </View>
          <ErrorText>{error}</ErrorText>
        </ScrollView>
        <View style={{ gap: space.sm }}>
          {allOverlap && !editing ? null : <Button disabled={allOverlap} label={editing ? '이 날은 빼고 저장하기' : `${rest}회 정기 예약 만들기`} busy={busy} onPress={() => submit(overlaps.map((o) => o.date))} />}
          <Button variant={allOverlap ? 'primary' : 'plain'} label={editing ? '요일, 시각, 기간 바꾸기' : '요일, 시각 바꾸기'} onPress={() => setOverlaps([])} />
        </View>
      </View>
    );
  }

  return (
    <View style={{ flex: 1, gap: space.md }}>
      <ScrollView style={{ flex: 1 }} contentContainerStyle={{ gap: space.lg, paddingBottom: space.lg }} keyboardShouldPersistTaps="handled">
        <Field label="예약 제목" value={name} onChangeText={setName} maxLength={30} placeholder="정기 연습" />
        <View>
          {editing ? (
            <InfoRow label="공간" value={current.resourceName} />
          ) : (
            <PickRow label="공간" options={resources.map((r) => ({ value: r.resourceId, label: r.name }))} selected={[resourceId]} onPick={(id) => change(() => setResourceId(id))} />
          )}
          <PickRow
            label="요일"
            options={WEEKDAYS}
            selected={[day]}
            onPick={(d) => change(() => { setDay(d); setWeekOffset(0); })}
          />
          <SheetRow label="시간" value={hoursLabel(startHour, endHour)}>
            <NumberStepper
              label="시작"
              value={startHour}
              min={0}
              max={23}
              format={(h) => `${String(h).padStart(2, '0')}:00`}
              onChange={(h) => change(() => { setStartHour(h); setWeekOffset(0); if (endHour <= h) setEndHour(h + 1); })}
            />
            <NumberStepper
              label="끝"
              value={endHour}
              min={startHour + 1}
              max={24}
              format={(h) => `${String(h).padStart(2, '0')}:00`}
              onChange={(h) => change(() => setEndHour(h))}
            />
          </SheetRow>
          <SheetRow label="기간" value={`${monthDay(startsOn)} – ${monthDay(finalEndsOn)}`}>
            {editing ? (
              <DateHourPicker label="끝일" date={endsOn} minDate={minEndsOn} maxDate={lastEndsOn(current.startsOn)} onChange={(d) => change(() => setEndsOn(d))} />
            ) : (
              <>
                <DateHourPicker
                  label="첫 회차"
                  date={startsOn}
                  step={7}
                  minDate={firstOccurrence(day, startHour)}
                  onChange={(d) => change(() => setWeekOffset((n) => (d > startsOn ? n + 1 : n - 1)))}
                />
                <NumberStepper label="기간 (최대 6개월)" value={count} min={1} max={most} format={(n) => `${n}주`} onChange={(n) => change(() => setWeeks(n))} />
              </>
            )}
          </SheetRow>
          <MenuRow last={!withPeople} icon="my" title="담당자" sub={owner?.nickname ?? '나'} onPress={() => setPicking('owner')} />
          {withPeople ? <MenuRow last icon="club" title="함께 쓰는 사람" sub={people.length ? people.map(personName).join(', ') : '선택 안 함'} onPress={() => setPicking('people')} /> : null}
        </View>
        <Note>
          {editing
            ? rescheduled
              ? '시작 전 회차를 모두 새로 만들어요. 한 회차만 취소한 날, 한 회차만 바꾼 담당자는 이어지지 않아요.'
              : '시작 전 회차만 바뀌어요.'
            : `매주 ${weekdayName(day)}요일 ${count}회, 만들면 바로 확정돼요. 겹치는 회차는 빼고 만들어요.`}
          {withPeople && people.length ? ' 함께 쓰는 사람의 내 예약에도 회차마다 보여요.' : ''}
        </Note>
        {children}
        <ErrorText>{error}</ErrorText>
      </ScrollView>
      <Button label={editing ? '저장하기' : '정기 예약 만들기'} disabled={!valid} busy={busy} onPress={() => submit([])} />
      <MemberPicker
        clubId={clubId}
        visible={picking === 'owner'}
        title="담당자"
        multiple={false}
        exclude={[]}
        initial={[]}
        onDone={([picked]) => {
          setPicking(null);
          setPeople((now) => now.filter((p) => p.userId !== picked.userId));
          change(() => setOwner(picked));
        }}
        onClose={() => setPicking(null)}
      />
      <MemberPicker
        clubId={clubId}
        visible={picking === 'people'}
        title="함께 쓰는 사람"
        multiple
        exclude={[owner?.userId ?? myId]}
        initial={people}
        onDone={(picked) => {
          setPicking(null);
          setPeople(picked);
        }}
        onClose={() => setPicking(null)}
      />
    </View>
  );
}
