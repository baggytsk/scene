import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { TimePicker } from '../event/MonthGrid';
import { MenuRow } from '../ui/blocks';
import { Button, ChipGroup, ErrorText, InfoRow, Label, Note, Section, Sheet } from '../ui/kit';
import { space } from '../ui/tokens';
import type { PracticeTime } from './api';
import { DAYS, dayCodes } from './codes';

const MAX = 14;
const MINUTES = [0, 10, 20, 30, 40, 50];
const DAY_OPTIONS = dayCodes.map((value) => ({ value, label: DAYS[value] }));
/** 월요일부터, 시작 시각 순. 서버의 겹침 기준과도 같다 */
const order = (t: PracticeTime) => `${dayCodes.indexOf(t.day)} ${t.startsAt}`;
const clock = (h: number, m: number) => `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`;

/** '19:00–22:00', 자정을 넘기면 '22:00–다음 날 02:00' */
export const practiceHours = (t: PracticeTime) => `${t.startsAt}–${t.endsAt < t.startsAt ? '다음 날 ' : ''}${t.endsAt}`;
export const practiceLabel = (t: PracticeTime) => `${DAYS[t.day]}요일 ${practiceHours(t)}`;

/** 정기 연습 시간 정하기. 소개에만 보이고 예약과 상관없다 */
export function PracticeTimes({ value, onChange }: { value: PracticeTime[]; onChange: (value: PracticeTime[]) => void }) {
  /** 고치는 줄 번호. value.length면 새 줄 */
  const [editing, setEditing] = useState<number>();
  const put = (next: PracticeTime[]) => {
    onChange([...next].sort((a, b) => order(a).localeCompare(order(b))));
    setEditing(undefined);
  };
  return (
    <View>
      <Section title="정기 연습 (선택)" />
      {value.map((t, i) => (
        <InfoRow key={order(t)} label={`${DAYS[t.day]}요일`} value={practiceHours(t)} onPress={() => setEditing(i)} />
      ))}
      {value.length < MAX ? <MenuRow last icon="plus" title="연습 시간 추가하기" onPress={() => setEditing(value.length)} /> : null}
      <Note>소개에만 보여요. 연습실 예약은 정기 예약에서 따로 잡아요.</Note>
      {editing !== undefined ? (
        <TimeSheet
          first={value[editing] ?? { day: 'FRIDAY', startsAt: '19:00', endsAt: '21:00' }}
          others={value.filter((_, i) => i !== editing)}
          onClose={() => setEditing(undefined)}
          onSave={(t) => put([...value.filter((_, i) => i !== editing), t])}
          onRemove={value[editing] ? () => put(value.filter((_, i) => i !== editing)) : undefined}
        />
      ) : null}
    </View>
  );
}

function TimeSheet({ first, others, onSave, onRemove, onClose }: { first: PracticeTime; others: PracticeTime[]; onSave: (t: PracticeTime) => void; onRemove?: () => void; onClose: () => void }) {
  const [time, setTime] = useState(first);
  const error =
    time.startsAt === time.endsAt ? '시작과 끝이 같아요' : others.some((t) => order(t) === order(time)) ? '같은 요일, 같은 시각에 시작하는 연습이 있어요' : undefined;
  const picker = (key: 'startsAt' | 'endsAt') => {
    const [hour, minute] = time[key].split(':').map(Number);
    return <TimePicker hour={hour} minute={minute} choices={MINUTES} wrap onChange={(h, m) => setTime({ ...time, [key]: clock(h, m) })} />;
  };
  return (
    <Sheet pinned title={practiceLabel(time)} onClose={onClose}>
      <ScrollView style={{ flexGrow: 0, flexShrink: 1 }} contentContainerStyle={{ gap: space.lg }}>
        <ChipGroup options={DAY_OPTIONS} selected={[time.day]} onPick={(day) => setTime({ ...time, day })} />
        <View style={{ gap: space.sm }}>
          <Label>시작</Label>
          {picker('startsAt')}
        </View>
        <View style={{ gap: space.sm }}>
          <Label>끝</Label>
          {picker('endsAt')}
        </View>
        <ErrorText>{error}</ErrorText>
      </ScrollView>
      <Button label="확인" onPress={() => onSave(time)} disabled={!!error} />
      {onRemove ? <Button variant="plain" label="이 시간 빼기" onPress={onRemove} /> : null}
    </Sheet>
  );
}
