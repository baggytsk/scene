import { useState, type ReactNode } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../api/errors';
import { useKnowsNewFields, useKnowsOpening } from '../club/api';
import { RadioCard } from '../ui/blocks';
import { Button, ChipGroup, ErrorText, Field, Label, Note, PickRow, Section, SheetRow, SwitchRow } from '../ui/kit';
import { space } from '../ui/tokens';
import { useResources, type Resource, type ResourceRequest } from './api';
import { NumberStepper } from './DateHourPicker';
import { closeText, openText } from './hours';
import { ALWAYS_DAYS, openingPreview, WEEKLY_MIN_DAYS } from './opening';
import { todaySeoul, weekdayName } from './seoul';

const MODES = [
  { value: 'APPROVAL', label: '승인 필요' },
  { value: 'AUTO', label: '바로 예약' },
] as const;

const ALWAYS = { value: 'ALWAYS', label: '항상 열려 있어요', sub: '1년 뒤까지 예약할 수 있어요.' } as const;
const OPENINGS = [
  { value: 'DAILY', label: '매일 조금씩 열려요', sub: '자정마다 하루씩 새로 열려요.' },
  { value: 'WEEKLY', label: '매주 정해진 요일에 열려요', sub: '고른 요일에 다음 기간이 한 번에 열려요.' },
] as const;

const WEEKDAYS = [1, 2, 3, 4, 5, 6, 7].map((value) => ({ value, label: `${weekdayName(value)}요일` }));

/** 0은 제한 없음 */
const HOURS = Array.from({ length: 25 }, (_, value) => ({ value, label: value ? `${value}시간` : '제한 없음' }));

/** 새 공간의 처음 값. 이미 만든 공간은 저장된 값 그대로 */
const FIRST_MAX_HOURS = 3;
const FIRST_WINDOW_DAYS = 14;

/** 빈 칸은 제한 없음 (정원) */
function optionalNumber(text: string): number | undefined {
  const n = Number(text.trim());
  return text.trim() && Number.isInteger(n) ? n : undefined;
}

/** 시작과 끝이 같으면 가던 쪽으로 한 칸 더. 더 갈 곳이 없으면 다른 쪽을 한 칸 옮긴다 */
function apart(next: { openHour: number; closeHour: number }, moved: 'openHour' | 'closeHour', step: number) {
  if (next.openHour !== next.closeHour) return next;
  const [min, max] = moved === 'openHour' ? [0, 23] : [1, 24];
  const further = next[moved] + step;
  if (further >= min && further <= max) return { ...next, [moved]: further };
  return moved === 'openHour' ? { ...next, closeHour: next.closeHour - step } : { ...next, openHour: next.openHour - step };
}

/** S-45 공간 만들기 · 고치기 */
export function ResourceForm({
  clubId,
  current,
  busy,
  onSubmit,
  children,
}: {
  clubId: string;
  current?: Resource;
  busy: boolean;
  onSubmit: (body: ResourceRequest) => Promise<void>;
  /** 고치기 화면의 딸린 줄 (삭제 등) */
  children?: ReactNode;
}) {
  const [name, setName] = useState(current?.name ?? '');
  const [mode, setMode] = useState<ResourceRequest['approvalMode']>(current?.approvalMode ?? 'APPROVAL');
  // 앞 서버가 매주 여는 공간의 기간을 7일보다 줄여 놓았으면 서버가 세는 7일로 보이고 그대로 저장된다
  const [windowDays, setWindowDays] = useState(Math.max(current?.bookingWindowDays ?? FIRST_WINDOW_DAYS, current?.bookingOpenWeekday ? WEEKLY_MIN_DAYS : 1));
  /** 여는 요일 1(월) ~ 7(일). 없으면 매일 */
  const [openWeekday, setOpenWeekday] = useState(current?.bookingOpenWeekday);
  const [maxHours, setMaxHours] = useState(current ? (current.maxHours ?? 0) : FIRST_MAX_HOURS);
  const [open, setOpen] = useState({ openHour: current?.openHour ?? 0, closeHour: current?.closeHour ?? 24 });
  const [capacity, setCapacity] = useState(current?.capacity ? String(current.capacity) : '');
  const [notice, setNotice] = useState(current?.notice ?? '');
  const [consent, setConsent] = useState(current?.noticeConsentRequired ?? false);
  const [returns, setReturns] = useState(current?.returnRecordEnabled ?? false);
  const [error, setError] = useState<unknown>();
  const knowsNew = useKnowsNewFields(clubId);
  const knowsOpening = useKnowsOpening(clubId);
  const withOpenHours = current ? current.openHour !== undefined : knowsNew;
  // 여는 방식을 모르는 앞 서버는 마지막 날도 주지 않는다
  const withOpening = current ? current.bookableUntil !== undefined : knowsOpening;
  const preview = openingPreview(todaySeoul(), windowDays, openWeekday);
  // 1년까지 받는 서버인가. 순서 바꾸기가 함께 생겨 그것으로 안다
  const withAlways = useResources(clubId).data?.reorderable === true;
  const opening = openWeekday ? 'WEEKLY' : windowDays >= ALWAYS_DAYS ? 'ALWAYS' : 'DAILY';
  const pickOpening = (value: 'DAILY' | 'WEEKLY' | 'ALWAYS') => {
    if (value === opening) return;
    if (value === 'ALWAYS') setWindowDays(ALWAYS_DAYS);
    else if (opening === 'ALWAYS') setWindowDays(FIRST_WINDOW_DAYS);
    setOpenWeekday(value === 'WEEKLY' ? (openWeekday ?? 1) : undefined);
    if (value === 'WEEKLY' && opening === 'DAILY') setWindowDays(Math.max(windowDays, WEEKLY_MIN_DAYS));
  };
  const field = (f: string) => (error instanceof ApiError ? error.fieldError(f) : undefined);

  const submit = async () => {
    setError(undefined);
    try {
      await onSubmit({
        name: name.trim(),
        approvalMode: mode,
        bookingWindowDays: windowDays,
        maxHours: maxHours || undefined,
        openHours: withOpenHours ? open : undefined,
        opening: withOpening ? { weekday: openWeekday } : undefined,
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
        <Section title="기본 정보" />
        <Field label="공간 이름" value={name} onChangeText={setName} maxLength={30} placeholder="연습실 A" error={field('name')} />
        <Field label="정원 (선택)" value={capacity} onChangeText={setCapacity} keyboardType="number-pad" maxLength={3} error={field('capacity')} />
        <Section title="예약 규칙" />
        <View style={{ gap: space.sm }}>
          <Label>승인 방식</Label>
          <ChipGroup options={MODES} selected={[mode]} onPick={setMode} />
        </View>
        {withOpening ? (
          <View style={{ gap: space.sm }}>
            <Label>예약이 열리는 방식</Label>
            {[...OPENINGS, ...(withAlways || opening === 'ALWAYS' ? [ALWAYS] : [])].map((o) => (
              <RadioCard key={o.value} outline title={o.label} sub={o.sub} on={o.value === opening} onPress={() => pickOpening(o.value)} />
            ))}
          </View>
        ) : null}
        <View>
          {withOpening && openWeekday ? <PickRow label="열리는 요일" options={WEEKDAYS} selected={[openWeekday]} onPick={setOpenWeekday} /> : null}
          {opening === 'ALWAYS' ? null : (
          <SheetRow label="예약 가능 기간" value={`${windowDays}일`} error={field('bookingWindowDays')}>
            <NumberStepper label="예약 가능 기간" value={windowDays} min={openWeekday ? WEEKLY_MIN_DAYS : 1} max={90} format={(n) => `${n}일`} onChange={setWindowDays} />
            {withOpening ? <Note>{openWeekday ? '열리는 날도 하루로 세요.' : '오늘도 하루로 세요.'}</Note> : null}
          </SheetRow>
          )}
          {withOpening && opening !== 'ALWAYS' ? (
            <View style={{ paddingVertical: space.md }}>
              <Note>
                지금 예약할 수 있는 날짜는 {preview.range}예요. {preview.next}
              </Note>
            </View>
          ) : null}
          <PickRow label="최대 예약 시간" options={HOURS} selected={[maxHours]} onPick={setMaxHours} error={field('maxHours')} />
          {withOpenHours ? (
            <SheetRow label="예약 가능 시간" value={openText(open) ?? '제한 없음'}>
              <NumberStepper label="시작" value={open.openHour} min={0} max={23} format={(h) => `${String(h).padStart(2, '0')}:00`} onChange={(h) => setOpen(apart({ ...open, openHour: h }, 'openHour', h - open.openHour))} />
              <NumberStepper label="끝" value={open.closeHour} min={1} max={24} format={(h) => closeText(open.openHour, h)} onChange={(h) => setOpen(apart({ ...open, closeHour: h }, 'closeHour', h - open.closeHour))} />
              <Note>00:00부터 24:00까지 고르면 제한이 없어요.</Note>
            </SheetRow>
          ) : null}
          <SwitchRow label="사용 후 기록 받기" sub="예약이 끝나면 사진과 메시지를 남길 수 있어요" value={returns} onChange={setReturns} />
        </View>
        <View style={{ gap: space.sm }}>
          <Field label="주의사항 (선택)" value={notice} onChangeText={setNotice} placeholder="시간표 위에 보여요" maxLength={500} multiline error={field('notice')} />
          {notice.trim() ? <SwitchRow label="예약 전에 동의받기" value={consent} onChange={setConsent} /> : null}
        </View>
        <Note>
          예약을 승인하는 사람은 이 제한 없이 예약할 수 있어요.
        </Note>
        {children}
        <ErrorText>{error && !(error instanceof ApiError && error.problem.errors?.length) ? messageOf(error) : undefined}</ErrorText>
      </ScrollView>
      <Button label={current ? '저장하기' : '공간 추가하기'} disabled={!name.trim()} busy={busy} onPress={submit} />
    </View>
  );
}
