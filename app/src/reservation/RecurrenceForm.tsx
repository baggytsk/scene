import { useState, type ReactNode } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf, occurrencesOf } from '../api/errors';
import { useMe } from '../auth/session';
import { useKnowsNewFields } from '../club/api';
import { Button, ErrorText, Field, InfoRow, Note, PickRow, Row, SheetRow, Text } from '../ui/kit';
import { space, type } from '../ui/tokens';
import type { Recurrence, Resource } from './api';
import { DateHourPicker, NumberStepper } from './DateHourPicker';
import { personName, takenBy } from './codes';
import { MemberPicker, type Person } from './MemberPicker';
import { endsOnOf, firstOccurrence, hoursLabel, lastEndsOn, maxWeeks } from './recurrence';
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
  children,
}: {
  clubId: string;
  resources: Resource[];
  /** 고치기면 지금 값 */
  current?: Recurrence;
  busy: boolean;
  /** 실패하면 던진다 */
  onSubmit: (input: RecurrenceInput) => Promise<void>;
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
  const [error, setError] = useState<string>();

  // 만들기: 요일 · 시작 시를 바꾸면 첫 회차를 다시 구한다
  const startsOn = current?.startsOn ?? addDays(firstOccurrence(day, startHour), weekOffset * 7);
  const most = maxWeeks(startsOn);
  const count = Math.min(weeks, most);
  const finalEndsOn = editing ? endsOn : endsOnOf(startsOn, count);
  const minEndsOn = startsOn > todaySeoul() ? startsOn : todaySeoul();
  const rescheduled = editing && (day !== current.weekday || startHour !== current.startHour || endHour !== current.endHour);
  const allOverlap = !editing && overlaps.length >= count;
  const valid = !!resourceId && name.trim().length > 0 && endHour > startHour;

  const change = (fn: () => void) => {
    fn();
    setOverlaps([]);
    setError(undefined);
  };

  const submit = async (skipDates: string[]) => {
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
    } catch (e) {
      const found = occurrencesOf(e);
      setOverlaps(found);
      if (!found.length) setError(messageOf(e));
    }
  };

  return (
    <View style={{ flex: 1, gap: space.md }}>
      <ScrollView style={{ flex: 1 }} contentContainerStyle={{ gap: space.lg, paddingBottom: space.lg }} keyboardShouldPersistTaps="handled">
        <Field label="이름" value={name} onChangeText={setName} maxLength={30} placeholder="정기 연습" />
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
          <InfoRow label="담당자" value={owner?.nickname ?? '나'} onPress={() => setPicking('owner')} />
          {withPeople ? <InfoRow label="함께 쓰는 부원" value={people.length ? people.map(personName).join(', ') : '선택 안 함'} onPress={() => setPicking('people')} /> : null}
        </View>
        <Note>
          {editing
            ? rescheduled
              ? '시작 전 회차를 모두 새로 만들어요. 한 회차만 취소한 날, 한 회차만 바꾼 담당자는 이어지지 않아요.'
              : '시작 전 회차만 바뀌어요.'
            : `매주 ${weekdayName(day)}요일 ${count}회, 만들면 바로 확정돼요. 겹치는 회차는 빼고 만들어요.`}
          {withPeople && people.length ? ' 함께 쓰는 부원의 내 예약에도 회차마다 보여요.' : ''}
        </Note>
        {children}
        {overlaps.length ? (
          <View style={{ gap: space.sm }}>
            <Text style={type.bodyStrong}>{`쓸 수 없는 날 ${overlaps.length}개`}</Text>
            {overlaps.map((o) => (
              <Row key={o.date} title={monthDay(o.date)} subLines={2} sub={o.reservations.map(takenBy).join(' / ')} />
            ))}
            {allOverlap ? <ErrorText>모든 날이 겹쳐요. 요일이나 시각을 바꿔 주세요</ErrorText> : null}
          </View>
        ) : (
          <ErrorText>{error}</ErrorText>
        )}
      </ScrollView>
      {overlaps.length && !allOverlap ? (
        <Button label={editing ? '이 날은 빼고 저장' : '이 날은 빼고 만들기'} busy={busy} onPress={() => submit(overlaps.map((o) => o.date))} />
      ) : (
        <Button label={editing ? '저장하기' : '정기 예약 만들기'} disabled={!valid || allOverlap} busy={busy} onPress={() => submit([])} />
      )}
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
        title="함께 쓰는 부원"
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
