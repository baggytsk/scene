import { useState } from 'react';
import { ScrollView, Text, View } from 'react-native';
import { ApiError, messageOf } from '../api/errors';
import { Button, Chip, ErrorText, Field, Sub } from '../ui/kit';
import type { Resource, ResourceRequest } from './api';
import { NumberStepper } from './DateHourPicker';

/** 빈 칸은 제한 없음 (정원 · 1회 최대) */
function optionalNumber(text: string): number | undefined {
  const n = Number(text.trim());
  return text.trim() && Number.isInteger(n) ? n : undefined;
}

/** S-45 공간 만들기 · 고치기. 사용 후 기록(10번)은 아직 화면이 없어 지금 값을 그대로 보낸다 */
export function ResourceForm({
  current,
  busy,
  onSubmit,
}: {
  current?: Resource;
  busy: boolean;
  onSubmit: (body: ResourceRequest) => Promise<void>;
}) {
  const [name, setName] = useState(current?.name ?? '');
  const [mode, setMode] = useState<ResourceRequest['approvalMode']>(current?.approvalMode ?? 'APPROVAL');
  const [windowDays, setWindowDays] = useState(current?.bookingWindowDays ?? 14);
  const [maxHours, setMaxHours] = useState(current?.maxHours ? String(current.maxHours) : '');
  const [capacity, setCapacity] = useState(current?.capacity ? String(current.capacity) : '');
  const [notice, setNotice] = useState(current?.notice ?? '');
  const [error, setError] = useState<unknown>();
  const field = (f: string) => (error instanceof ApiError ? error.fieldError(f) : undefined);

  const submit = async () => {
    setError(undefined);
    try {
      await onSubmit({
        name: name.trim(),
        approvalMode: mode,
        bookingWindowDays: windowDays,
        maxHours: optionalNumber(maxHours),
        capacity: optionalNumber(capacity),
        notice: notice.trim() || undefined,
        returnRecordEnabled: current?.returnRecordEnabled ?? false,
      });
    } catch (e) {
      setError(e);
    }
  };

  return (
    <ScrollView contentContainerStyle={{ gap: 16, paddingBottom: 24 }} keyboardShouldPersistTaps="handled">
      <Field label="이름" value={name} onChangeText={setName} maxLength={30} placeholder="연습실 A" error={field('name')} />
      <View style={{ gap: 6 }}>
        <Text style={{ fontSize: 14, fontWeight: '600' }}>승인 방식</Text>
        <View style={{ flexDirection: 'row', gap: 6 }}>
          <Chip label="승인 필요" on={mode === 'APPROVAL'} onPress={() => setMode('APPROVAL')} />
          <Chip label="바로 확정" on={mode === 'AUTO'} onPress={() => setMode('AUTO')} />
        </View>
        <Sub>{mode === 'AUTO' ? '신청하면 바로 확정돼요' : '예약 승인 권한자가 승인해야 확정돼요'}</Sub>
      </View>
      <NumberStepper label="며칠 뒤까지 예약" value={windowDays} min={1} max={90} format={(n) => `${n}일`} onChange={setWindowDays} />
      <Field
        label="1회 최대 시간 (비우면 24시간)"
        value={maxHours}
        onChangeText={setMaxHours}
        keyboardType="number-pad"
        maxLength={2}
        error={field('maxHours')}
      />
      <Field label="정원 (선택)" value={capacity} onChangeText={setCapacity} keyboardType="number-pad" maxLength={3} error={field('capacity')} />
      <Field label="공지 (선택 · 시간표 위에 보여요)" value={notice} onChangeText={setNotice} maxLength={500} multiline error={field('notice')} />
      <Sub>예약 승인 권한자는 최대 시간 · 기간과 관계없이 잡을 수 있어요</Sub>
      <ErrorText>{error && !(error instanceof ApiError && error.problem.errors?.length) ? messageOf(error) : undefined}</ErrorText>
      <Button label={current ? '저장' : '만들기'} disabled={!name.trim()} busy={busy} onPress={submit} />
    </ScrollView>
  );
}
