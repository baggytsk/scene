import { useState } from 'react';
import { ScrollView, Text, View } from 'react-native';
import { messageOf, occurrencesOf } from '../api/errors';
import type { Member } from '../club/api';
import { Button, Chip, ErrorText, Field, Row, Sub } from '../ui/kit';
import type { Recurrence, Resource } from './api';
import { DateHourPicker, NumberStepper } from './DateHourPicker';
import { MemberPicker } from './MemberPicker';
import { endsOnOf, firstOccurrence, hoursLabel, lastEndsOn, maxWeeks } from './recurrence';
import { addDays, dayLabel, todaySeoul, weekdayName } from './seoul';

export type RecurrenceInput = {
  resourceId: string;
  name: string;
  weekday: number;
  startHour: number;
  endHour: number;
  startsOn: string;
  endsOn: string;
  ownerId?: string;
  skipDates: string[];
};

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
}: {
  clubId: string;
  resources: Resource[];
  /** 고치기면 지금 값 */
  current?: Recurrence;
  busy: boolean;
  /** 실패하면 던진다 */
  onSubmit: (input: RecurrenceInput) => Promise<void>;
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
  const [owner, setOwner] = useState<{ userId: string; nickname?: string } | null>(current?.owner ?? null);
  const [picking, setPicking] = useState(false);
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
        skipDates,
      });
    } catch (e) {
      const found = occurrencesOf(e);
      setOverlaps(found);
      if (!found.length) setError(messageOf(e));
    }
  };

  return (
    <ScrollView contentContainerStyle={{ gap: 16, paddingBottom: 24 }} keyboardShouldPersistTaps="handled">
      <View style={{ gap: 6 }}>
        <Text style={{ fontSize: 14, fontWeight: '600' }}>공간</Text>
        {editing ? (
          <Text style={{ fontSize: 16 }}>{current.resourceName}</Text>
        ) : (
          <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 6 }}>
            {resources.map((r) => (
              <Chip key={r.resourceId} label={r.name} on={resourceId === r.resourceId} onPress={() => change(() => setResourceId(r.resourceId))} />
            ))}
          </View>
        )}
      </View>
      <Field label="이름 (회차마다 목적으로 보여요)" value={name} onChangeText={setName} maxLength={30} placeholder="정기 연습" />
      <View style={{ gap: 6 }}>
        <Text style={{ fontSize: 14, fontWeight: '600' }}>요일</Text>
        <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 6 }}>
          {[1, 2, 3, 4, 5, 6, 7].map((d) => (
            <Chip key={d} label={weekdayName(d)} on={day === d} onPress={() => change(() => { setDay(d); setWeekOffset(0); })} />
          ))}
        </View>
      </View>
      <View style={{ flexDirection: 'row', gap: 24, flexWrap: 'wrap' }}>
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
      </View>
      {editing ? (
        <>
          <Sub>{`시작일 ${dayLabel(current.startsOn)}`}</Sub>
          <DateHourPicker
            label="끝일"
            date={endsOn}
            minDate={minEndsOn}
            maxDate={lastEndsOn(current.startsOn)}
            onChange={(d) => change(() => setEndsOn(d))}
          />
          {rescheduled ? (
            <Sub>시작 전 회차를 모두 새로 만들어요. 한 회차만 취소한 날 · 한 회차만 바꾼 담당자는 이어지지 않아요</Sub>
          ) : null}
        </>
      ) : (
        <>
          <DateHourPicker
            label="첫 회차"
            date={startsOn}
            step={7}
            minDate={firstOccurrence(day, startHour)}
            onChange={(d) => change(() => setWeekOffset((n) => (d > startsOn ? n + 1 : n - 1)))}
          />
          <NumberStepper label="기간" value={count} min={1} max={most} format={(n) => `${n}주`} onChange={(n) => change(() => setWeeks(n))} />
          <Sub>{`${dayLabel(startsOn)} ~ ${dayLabel(finalEndsOn)} · 매주 ${weekdayName(day)} ${hoursLabel(startHour, endHour)} · ${count}회 · 최대 6개월`}</Sub>
        </>
      )}
      <View>
        <Text style={{ fontSize: 14, fontWeight: '600' }}>담당자</Text>
        <Row title={owner?.nickname ?? '나'} sub="회차마다 담당자가 돼요" onPress={() => setPicking(true)} />
      </View>
      {overlaps.length ? (
        <View style={{ gap: 6 }}>
          <Text style={{ fontSize: 15, fontWeight: '600' }}>{`확정된 예약과 겹치는 날 ${overlaps.length}개`}</Text>
          <Sub>{overlaps.map((o) => dayLabel(o.date)).join(' · ')}</Sub>
          {allOverlap ? (
            <ErrorText>모든 날이 겹쳐요. 요일이나 시각을 바꿔 주세요</ErrorText>
          ) : (
            <Button
              label={editing ? '이 날은 빼고 저장' : '이 날은 빼고 만들기'}
              busy={busy}
              onPress={() => submit(overlaps.map((o) => o.date))}
            />
          )}
        </View>
      ) : (
        <>
          <ErrorText>{error}</ErrorText>
          <Button label={editing ? '저장' : '만들기'} disabled={!valid} busy={busy} onPress={() => submit([])} />
        </>
      )}
      <MemberPicker
        clubId={clubId}
        visible={picking}
        title="담당자"
        multiple={false}
        exclude={[]}
        initial={[]}
        onDone={([picked]: Member[]) => {
          setPicking(false);
          change(() => setOwner(picked));
        }}
        onClose={() => setPicking(false)}
      />
    </ScrollView>
  );
}
