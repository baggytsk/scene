import { useState, type ReactNode } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../api/errors';
import { Button, ErrorText, Field, Note, PickRow, SheetRow, SwitchRow } from '../ui/kit';
import { space } from '../ui/tokens';
import type { Resource, ResourceRequest } from './api';
import { NumberStepper } from './DateHourPicker';

const MODES = [
  { value: 'APPROVAL', label: '승인 필요' },
  { value: 'AUTO', label: '바로 예약' },
] as const;

/** 0은 제한 없음 */
const HOURS = Array.from({ length: 25 }, (_, value) => ({ value, label: value ? `${value}시간` : '제한 없음' }));

/** 새 공간의 처음 값. 이미 만든 공간은 저장된 값 그대로 */
const FIRST_MAX_HOURS = 3;

/** 빈 칸은 제한 없음 (정원) */
function optionalNumber(text: string): number | undefined {
  const n = Number(text.trim());
  return text.trim() && Number.isInteger(n) ? n : undefined;
}

/** S-45 공간 만들기 · 고치기 */
export function ResourceForm({
  current,
  busy,
  onSubmit,
  children,
}: {
  current?: Resource;
  busy: boolean;
  onSubmit: (body: ResourceRequest) => Promise<void>;
  /** 고치기 화면의 딸린 줄 (삭제 등) */
  children?: ReactNode;
}) {
  const [name, setName] = useState(current?.name ?? '');
  const [mode, setMode] = useState<ResourceRequest['approvalMode']>(current?.approvalMode ?? 'APPROVAL');
  const [windowDays, setWindowDays] = useState(current?.bookingWindowDays ?? 14);
  const [maxHours, setMaxHours] = useState(current ? (current.maxHours ?? 0) : FIRST_MAX_HOURS);
  const [capacity, setCapacity] = useState(current?.capacity ? String(current.capacity) : '');
  const [notice, setNotice] = useState(current?.notice ?? '');
  const [consent, setConsent] = useState(current?.noticeConsentRequired ?? false);
  const [returns, setReturns] = useState(current?.returnRecordEnabled ?? false);
  const [error, setError] = useState<unknown>();
  const field = (f: string) => (error instanceof ApiError ? error.fieldError(f) : undefined);

  const submit = async () => {
    setError(undefined);
    try {
      await onSubmit({
        name: name.trim(),
        approvalMode: mode,
        bookingWindowDays: windowDays,
        maxHours: maxHours || undefined,
        capacity: optionalNumber(capacity),
        notice: notice.trim() || undefined,
        returnRecordEnabled: returns,
        noticeConsentRequired: consent && !!notice.trim(),
      });
    } catch (e) {
      setError(e);
    }
  };

  return (
    <View style={{ flex: 1, gap: space.md }}>
      <ScrollView style={{ flex: 1 }} contentContainerStyle={{ gap: space.lg, paddingBottom: space.lg }} keyboardShouldPersistTaps="handled">
        <Field label="이름" value={name} onChangeText={setName} maxLength={30} placeholder="연습실 A" error={field('name')} />
        <View>
          <PickRow label="승인 방식" options={MODES} selected={[mode]} onPick={setMode} />
          <SheetRow label="며칠 뒤까지 예약" value={`${windowDays}일`}>
            <NumberStepper label="며칠 뒤까지 예약" value={windowDays} min={1} max={90} format={(n) => `${n}일`} onChange={setWindowDays} />
          </SheetRow>
          <PickRow label="최대 예약 시간" options={HOURS} selected={[maxHours]} onPick={setMaxHours} error={field('maxHours')} />
          <SwitchRow label="사용 후 기록 받기" sub="예약이 끝나면 담당자가 메시지와 사진을 남길 수 있어요" value={returns} onChange={setReturns} />
        </View>
        <Field label="정원 (선택)" value={capacity} onChangeText={setCapacity} keyboardType="number-pad" maxLength={3} error={field('capacity')} />
        <View style={{ gap: space.sm }}>
          <Field label="주의사항 (선택)" value={notice} onChangeText={setNotice} placeholder="시간표 위에 보여요" maxLength={500} multiline error={field('notice')} />
          {notice.trim() ? <SwitchRow label="예약 전에 동의받기" sub="예약할 때마다 주의사항을 보여 주고 동의를 받아요" value={consent} onChange={setConsent} /> : null}
        </View>
        <Note>
          {mode === 'AUTO' ? '신청하면 바로 확정돼요.' : '운영진이 승인해야 확정돼요.'} 예약을 승인하는 사람은 최대 예약 시간, 기간과 관계없이 잡을 수 있어요.
        </Note>
        {children}
        <ErrorText>{error && !(error instanceof ApiError && error.problem.errors?.length) ? messageOf(error) : undefined}</ErrorText>
      </ScrollView>
      <Button label={current ? '저장하기' : '공간 만들기'} disabled={!name.trim()} busy={busy} onPress={submit} />
    </View>
  );
}
