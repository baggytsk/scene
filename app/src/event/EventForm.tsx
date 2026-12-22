import { useNavigation, usePreventRemove } from 'expo-router';
import { useEffect, useState, type ReactNode } from 'react';
import { Pressable, ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../api/errors';
import { GENRES, REGIONS, genreCodes, regionCodes, type Genre, type Region } from '../club/codes';
import { addDays, monthOf, rangeLabel, seoulDate, seoulHour, seoulMinute, toIso, todaySeoul, label as timeText } from '../reservation/seoul';
import { Button, Check, Chip, ErrorText, Field, Header, Label, Screen, Sheet, Sub, Text, confirm, goBack } from '../ui/kit';
import { useFormScroll } from '../ui/keyboard';
import { color, radius, size, space, type } from '../ui/tokens';
import type { EventBody, EventDetail } from './api';
import { APPLY_METHODS, EVENT_KINDS, kindCodes, type ApplyMethod, type EventKind } from './codes';
import { toggled } from './FilterSheet';
import { MonthGrid, TimePicker } from './MonthGrid';
import { PosterField, usePosters } from './Posters';

type Draft = {
  title: string;
  kind?: EventKind;
  genres: Genre[];
  startsAt: string;
  endsAt: string;
  region?: Region;
  placeName: string;
  address: string;
  hostClubId?: string;
  paid?: boolean;
  applyMethod?: ApplyMethod;
  onsiteAlso: boolean;
  externalUrl: string;
  description: string;
  lineup: string;
  eligibility: string;
  notes: string;
  instagramUrl: string;
};

const HOUR = 3600_000;
const MAX_LENGTH = 7 * 24 * HOUR;

/** 새 행사: 일주일 뒤 저녁 두 시간 */
function blank(hostClubId?: string): Draft {
  const day = addDays(todaySeoul(), 7);
  return {
    title: '', genres: [], startsAt: toIso(day, 18), endsAt: toIso(day, 20), placeName: '', address: '', hostClubId,
    onsiteAlso: false, externalUrl: '', description: '', lineup: '', eligibility: '', notes: '', instagramUrl: '',
  };
}

/** 고치기: 검수 대상 8칸은 상세가 아니라 manage.form으로 채운다 (공개본으로 채우면 대기 중인 수정본을 되돌린다) */
function draftOf(e: EventDetail): Draft {
  const f = e.manage?.form ?? e;
  return {
    title: e.title, kind: e.kind, genres: e.genres, startsAt: f.startsAt, endsAt: f.endsAt, region: f.region,
    placeName: f.placeName, address: f.address, paid: e.paid, applyMethod: f.applyMethod, onsiteAlso: f.onsiteAlso,
    externalUrl: f.externalUrl ?? '', description: e.description ?? '', lineup: e.lineup ?? '', eligibility: e.eligibility ?? '',
    notes: e.notes ?? '', instagramUrl: e.instagramUrl ?? '',
  };
}

type Errors = Partial<Record<keyof Draft | 'posterIds' | 'form', string>>;
const FIRST_STEP: (keyof Errors)[] = ['posterIds', 'title', 'kind', 'genres', 'startsAt', 'endsAt', 'region', 'placeName', 'address'];
const isUrl = (v: string) => /^https?:\/\/\S+$/i.test(v.trim());

function checkFirst(d: Draft): Errors {
  const e: Errors = {};
  if (!d.title.trim()) e.title = '행사명을 적어 주세요';
  if (!d.kind) e.kind = '형태를 골라 주세요';
  const length = Date.parse(d.endsAt) - Date.parse(d.startsAt);
  if (length <= 0) e.endsAt = '끝은 시작보다 뒤여야 해요';
  else if (length > MAX_LENGTH) e.endsAt = '행사는 7일까지예요';
  if (!d.region) e.region = '지역을 골라 주세요';
  if (!d.placeName.trim()) e.placeName = '장소 이름을 적어 주세요';
  if (!d.address.trim()) e.address = '주소를 적어 주세요';
  return e;
}

function checkSecond(d: Draft): Errors {
  const e: Errors = {};
  if (d.paid === undefined) e.paid = '참가비를 골라 주세요';
  if (!d.applyMethod) e.applyMethod = '신청 방식을 골라 주세요';
  if (d.applyMethod === 'EXTERNAL' && !isUrl(d.externalUrl)) e.externalUrl = 'http:// 또는 https://로 시작하는 주소를 넣어 주세요';
  if (d.instagramUrl.trim() && !isUrl(d.instagramUrl)) e.instagramUrl = 'http:// 또는 https://로 시작하는 주소를 넣어 주세요';
  return e;
}

/**
 * S-24 · S-25 행사 등록 · 수정이 함께 쓰는 두 단계 폼. 임시저장은 없고, 나가려 하면 묻는다.
 * onSubmit은 저장한 뒤 화면을 옮길 함수를 돌려준다. 실패하면 던진다 (쓴 내용은 남는다)
 */
export function EventForm({
  heading,
  event,
  clubs,
  hostClubId,
  submitLabel,
  note,
  onSubmit,
}: {
  heading: string;
  /** 고치기면 지금 행사 */
  event?: EventDetail;
  /** 주최로 고를 수 있는 동아리 (만들 때만) */
  clubs?: { clubId: string; name: string }[];
  hostClubId?: string;
  submitLabel: string;
  note: string;
  onSubmit: (body: EventBody, hostClubId?: string) => Promise<() => void>;
}) {
  const [draft, setDraft] = useState<Draft>(() => (event ? draftOf(event) : blank(hostClubId)));
  const posters = usePosters(event?.posters);
  const [step, setStep] = useState<1 | 2>(1);
  const [errors, setErrors] = useState<Errors>({});
  const [busy, setBusy] = useState(false);
  const [dirty, setDirty] = useState(false);
  const scroll = useFormScroll();

  const posterKeys = posters.items.map((p) => p.key).join();
  const [firstPosters] = useState(posterKeys);
  const touched = dirty || posterKeys !== firstPosters;
  const leave = useConfirmLeave(touched, step === 2 ? () => go(1) : undefined);

  const set = <K extends keyof Draft>(key: K, value: Draft[K]) => {
    setDirty(true);
    setDraft((d) => ({ ...d, [key]: value }));
    setErrors((e) => ({ ...e, [key]: undefined, form: undefined }));
  };
  const go = (to: 1 | 2) => {
    setStep(to);
    scroll.toTop();
  };
  /** 시작을 옮기면 길이를 지켜 끝도 옮긴다 */
  const setStart = (startsAt: string) => {
    const length = Date.parse(draft.endsAt) - Date.parse(draft.startsAt);
    set('startsAt', startsAt);
    if (length > 0) set('endsAt', isoAt(Date.parse(startsAt) + length));
  };

  const goNext = () => {
    const found = checkFirst(draft);
    // 이미 시작한 행사는 설명만 고칠 수 있으므로 일시를 바꿨을 때만 본다 (서버 규칙과 같음)
    if (draft.startsAt !== (event ? draftOf(event).startsAt : undefined) && Date.parse(draft.startsAt) <= Date.now()) {
      found.startsAt = '지난 일시로는 등록할 수 없어요';
    }
    setErrors(found);
    if (Object.keys(found).length === 0) go(2);
    else scroll.toTop(true);
  };

  const submit = async () => {
    const found = checkSecond(draft);
    if (posters.failed) found.form = '올리지 못한 포스터가 있어요. 다시 올리거나 빼 주세요.';
    setErrors(found);
    if (Object.keys(found).length > 0) return;
    setBusy(true);
    try {
      leave(await onSubmit(bodyOf(draft, posters.ids), draft.hostClubId));
    } catch (e) {
      const next: Errors = {};
      if (e instanceof ApiError) {
        // 본문 칸은 event.title처럼 온다
        for (const { field, reason } of e.problem.errors ?? []) next[field.replace(/^event\./, '').replace(/\[.*$/, '') as keyof Errors] = reason;
      }
      if (Object.keys(next).length === 0) next.form = messageOf(e);
      setErrors(next);
      if (Object.keys(next).some((k) => FIRST_STEP.includes(k as keyof Errors))) go(1);
    } finally {
      setBusy(false);
    }
  };

  const methods: ApplyMethod[] = event && draftOf(event).applyMethod === 'IN_APP' ? ['IN_APP', 'EXTERNAL', 'ONSITE'] : ['EXTERNAL', 'ONSITE'];

  return (
    <Screen
      footer={
        scroll.typing ? undefined : step === 1 ? (
          <Button label="다음" onPress={goNext} />
        ) : (
          <>
            <ErrorText>{errors.form}</ErrorText>
            <Button label={posters.pending ? '포스터를 올리는 중이에요' : submitLabel} onPress={submit} busy={busy} disabled={posters.pending} />
          </>
        )
      }
    >
      <Header title={heading} right={<Sub>{`${step} / 2`}</Sub>} onBack={step === 2 ? () => go(1) : goBack} />
      <ScrollView {...scroll.scrollProps} keyboardDismissMode="on-drag" contentContainerStyle={{ gap: space.xl, paddingBottom: space.xxl }} keyboardShouldPersistTaps="handled">
        {step === 1 ? (
          <>
            <PosterField posters={posters} />
            <ErrorText>{errors.posterIds}</ErrorText>
            <Field onFocus={scroll.onFocus} label="행사명" value={draft.title} onChangeText={(v) => set('title', v)} error={errors.title} maxLength={100} />
            <Choices label="형태" error={errors.kind}>
              {kindCodes.map((k) => (
                <Chip key={k} label={EVENT_KINDS[k]} on={draft.kind === k} onPress={() => set('kind', k)} />
              ))}
            </Choices>
            <Choices label="장르 (선택 · 여러 개)" error={errors.genres}>
              {genreCodes.map((g) => (
                <Chip key={g} label={GENRES[g]} on={draft.genres.includes(g)} onPress={() => set('genres', toggled(draft.genres, g))} />
              ))}
            </Choices>
            <DateTimeField label="시작" value={draft.startsAt} onChange={setStart} error={errors.startsAt} />
            <DateTimeField label="끝" value={draft.endsAt} onChange={(v) => set('endsAt', v)} error={errors.endsAt} minDate={seoulDate(draft.startsAt)} />
            <Sub>{`${rangeLabel(draft.startsAt, draft.endsAt)} · 서울 시각`}</Sub>
            <Choices label="지역" error={errors.region}>
              {regionCodes.map((r) => (
                <Chip key={r} label={REGIONS[r]} on={draft.region === r} onPress={() => set('region', r)} />
              ))}
            </Choices>
            <Field onFocus={scroll.onFocus} label="장소 이름" placeholder="예: 홍대 연습실 B1" value={draft.placeName} onChangeText={(v) => set('placeName', v)} error={errors.placeName} maxLength={100} />
            <Field onFocus={scroll.onFocus} label="주소" placeholder="지도에서 찾을 수 있는 주소" value={draft.address} onChangeText={(v) => set('address', v)} error={errors.address} maxLength={200} />
          </>
        ) : (
          <>
            {clubs?.length ? (
              <Choices label="주최">
                <Chip label="개인" on={!draft.hostClubId} onPress={() => set('hostClubId', undefined)} />
                {clubs.map((c) => (
                  <Chip key={c.clubId} label={c.name} on={draft.hostClubId === c.clubId} onPress={() => set('hostClubId', c.clubId)} />
                ))}
              </Choices>
            ) : null}
            <Choices label="참가비" error={errors.paid}>
              <Chip label="무료" on={draft.paid === false} onPress={() => set('paid', false)} />
              <Chip label="유료" on={draft.paid === true} onPress={() => set('paid', true)} />
            </Choices>
            <Choices label="신청 방식" error={errors.applyMethod}>
              {methods.map((m) => (
                <Chip key={m} label={APPLY_METHODS[m]} on={draft.applyMethod === m} onPress={() => set('applyMethod', m)} />
              ))}
            </Choices>
            {draft.applyMethod === 'EXTERNAL' ? (
              <Field onFocus={scroll.onFocus} label="신청 링크" placeholder="https://" value={draft.externalUrl} onChangeText={(v) => set('externalUrl', v)} error={errors.externalUrl} maxLength={500} autoCapitalize="none" autoCorrect={false} keyboardType="url" />
            ) : null}
            {draft.applyMethod && draft.applyMethod !== 'ONSITE' ? (
              <Check label="현장에서도 신청할 수 있어요" checked={draft.onsiteAlso} onToggle={() => set('onsiteAlso', !draft.onsiteAlso)} />
            ) : null}
            <Field onFocus={scroll.onFocus} label="소개 (선택)" placeholder="행사 소개를 적어 주세요" value={draft.description} onChangeText={(v) => set('description', v)} error={errors.description} maxLength={5000} multiline />
            <Field onFocus={scroll.onFocus} label="라인업 (선택)" placeholder="저지 · 게스트 · DJ · MC" value={draft.lineup} onChangeText={(v) => set('lineup', v)} error={errors.lineup} maxLength={1000} multiline />
            <Field onFocus={scroll.onFocus} label="참가 자격 (선택)" value={draft.eligibility} onChangeText={(v) => set('eligibility', v)} error={errors.eligibility} maxLength={1000} multiline />
            <Field onFocus={scroll.onFocus} label="유의사항 (선택)" placeholder="현장 가격 · 환불 · 준비물" value={draft.notes} onChangeText={(v) => set('notes', v)} error={errors.notes} maxLength={1000} multiline />
            <Field onFocus={scroll.onFocus} label="인스타그램 링크 (선택)" placeholder="https://" value={draft.instagramUrl} onChangeText={(v) => set('instagramUrl', v)} error={errors.instagramUrl} maxLength={300} autoCapitalize="none" autoCorrect={false} keyboardType="url" />
            <Sub>{note}</Sub>
          </>
        )}
      </ScrollView>
    </Screen>
  );
}

/** ms → 서울 분 단위 ISO */
function isoAt(ms: number): string {
  const iso = new Date(ms).toISOString();
  return toIso(seoulDate(iso), seoulHour(iso), seoulMinute(iso));
}

function bodyOf(d: Draft, posterIds: string[]): EventBody {
  const text = (v: string) => v.trim() || undefined;
  return {
    title: d.title.trim(),
    kind: d.kind!,
    genres: d.genres,
    startsAt: d.startsAt,
    endsAt: d.endsAt,
    region: d.region!,
    placeName: d.placeName.trim(),
    address: d.address.trim(),
    paid: d.paid!,
    applyMethod: d.applyMethod!,
    // 현장 접수만인 행사에는 '현장도 가능'을, 외부 신청이 아니면 링크를 보내지 않는다 (서버 400)
    onsiteAlso: d.applyMethod !== 'ONSITE' && d.onsiteAlso,
    externalUrl: d.applyMethod === 'EXTERNAL' ? text(d.externalUrl) : undefined,
    posterIds,
    description: text(d.description),
    lineup: text(d.lineup),
    eligibility: text(d.eligibility),
    notes: text(d.notes),
    instagramUrl: text(d.instagramUrl),
  };
}

function Choices({ label, error, children }: { label: string; error?: string; children: ReactNode }) {
  return (
    <View style={{ gap: space.sm }}>
      <Label>{label}</Label>
      <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: space.sm }}>{children}</View>
      <ErrorText>{error}</ErrorText>
    </View>
  );
}

/** 누르면 달력 + 시각 시트 */
function DateTimeField({ label, value, minDate, error, onChange }: { label: string; value: string; minDate?: string; error?: string; onChange: (iso: string) => void }) {
  const [open, setOpen] = useState(false);
  const date = seoulDate(value);
  const hour = seoulHour(value);
  const minute = seoulMinute(value);
  const [month, setMonth] = useState(monthOf(date));
  const today = todaySeoul();
  return (
    <View style={{ gap: space.sm }}>
      <Label>{label}</Label>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel={`${label} ${timeText(value)}`}
        onPress={() => {
          setMonth(monthOf(date));
          setOpen(true);
        }}
        style={{ height: size.field, borderRadius: radius.lg, backgroundColor: color.fill, paddingHorizontal: 18, justifyContent: 'center' }}
      >
        <Text style={type.body}>{timeText(value)}</Text>
      </Pressable>
      <ErrorText>{error}</ErrorText>
      {open ? (
        <Sheet title={`${label} · ${timeText(value)}`} onClose={() => setOpen(false)}>
          <ScrollView style={{ flexGrow: 0 }} contentContainerStyle={{ gap: space.lg }}>
            <MonthGrid month={month} selected={date} today={today} minDate={minDate ?? today} onMonth={setMonth} onSelect={(d) => onChange(toIso(d, hour, minute))} />
            <TimePicker hour={hour} minute={minute} onChange={(h, m) => onChange(toIso(date, h, m))} />
          </ScrollView>
          <Button label="확인" onPress={() => setOpen(false)} />
        </Sheet>
      ) : null}
    </View>
  );
}

/**
 * 쓰던 내용이 있으면 뒤로 갈 때 묻는다. 두 번째 단계의 뒤로(제스처 · Android 버튼)는 첫 단계로.
 * 돌려준 함수는 막기를 먼저 풀고 그다음 화면을 옮긴다. 막은 채로 옮기면 같은 이동이 끝없이 되돌아온다
 */
function useConfirmLeave(active: boolean, toPrevStep?: () => void) {
  const navigation = useNavigation();
  const [move, setMove] = useState<{ go: () => void } | null>(null);
  const leave = (go: () => void) => setMove({ go });
  usePreventRemove(!move && (active || !!toPrevStep), ({ data }) => {
    const proceed = () => leave(() => navigation.dispatch(data.action));
    const kind = data.action.type;
    if (kind !== 'GO_BACK' && kind !== 'POP') {
      proceed();
    } else if (toPrevStep) {
      toPrevStep();
    } else {
      void confirm('작성한 내용이 사라져요', '나가면 저장되지 않아요.', '나가기').then((ok) => ok && proceed());
    }
  });
  // usePreventRemove보다 뒤에 있어야 막기가 풀린 다음에 돈다
  useEffect(() => move?.go(), [move]);
  return leave;
}
