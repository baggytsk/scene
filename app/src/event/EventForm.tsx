import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { PhotoField, usePhotos } from '../PhotoField';
import { uploadPhoto, type PickedPhoto } from '../photo';
import { ApiError, messageOf } from '../api/errors';
import { EVENT_GENRE_OPTIONS, REGION_OPTIONS, type Genre, type Region } from '../club/codes';
import { addDays, deviceIsNotSeoul, seoulDate, seoulHour, seoulMinute, toIso, todaySeoul, weekdayName } from '../reservation/seoul';
import { Button, ErrorText, Field, Header, HeaderNote, InfoRow, Note, PickRow, Screen, SwitchRow, goBack } from '../ui/kit';
import { useFormScroll } from '../ui/keyboard';
import { useConfirmLeave } from '../ui/leave';
import { space } from '../ui/tokens';
import type { EventBody, EventDetail } from './api';
import { APPLY_METHODS, EVENT_KINDS, TAB_KINDS, applyMethods, isClass, kindCodes, type ApplyMethod, type EventKind, type EventTab } from './codes';
import { DateTimeField } from './DateTimeField';
import { toggled } from './filter';
import { WEEKDAY_CODES, weekdayOf, type Weekly } from './when';

const WEEKDAYS = WEEKDAY_CODES.map((value, i) => ({ value, label: `${weekdayName(i + 1)}요일` }));
const METHODS = applyMethods.map((value) => ({ value, label: APPLY_METHODS[value] }));
const FEES = [
  { value: 'FREE', label: '무료' },
  { value: 'PAID', label: '유료' },
] as const;

type TimeKnown = NonNullable<EventDetail['source']>['timeKnown'];
const TIMES = [
  { value: 'FULL', label: '시작과 끝' },
  { value: 'START_ONLY', label: '시작만' },
  { value: 'DATE_ONLY', label: '날짜만' },
] as const;

type Draft = {
  title: string;
  kinds: EventKind[];
  genres: Genre[];
  startsAt: string;
  endsAt: string;
  /** 매주 하는 수업. 일시는 첫 수업 */
  weekly?: Weekly;
  region?: Region;
  placeName: string;
  address: string;
  hostClubId?: string;
  paid?: boolean;
  applyMethod?: ApplyMethod;
  onsiteAlso: boolean;
  externalUrl: string;
  /** 없으면 마감 없음 */
  externalClosesAt?: string;
  description: string;
  lineup: string;
  eligibility: string;
  notes: string;
  instagramUrl: string;
  /** 모은 행사만 */
  source?: { hostName: string; priceNote: string; timeKnown: TimeKnown };
};

const HOUR = 3600_000;
const DAY = 24 * HOUR;
const MAX_LENGTH = 7 * DAY;

/** 새 행사: 일주일 뒤 저녁 두 시간 */
function blank(tab: EventTab, hostClubId?: string): Draft {
  const day = addDays(todaySeoul(), 7);
  return {
    title: '', kinds: tab === 'class' ? ['CLASS'] : [], genres: [], startsAt: toIso(day, 18), endsAt: toIso(day, 20), placeName: '', address: '', hostClubId,
    onsiteAlso: false, externalUrl: '', description: '', lineup: '', eligibility: '', notes: '', instagramUrl: '',
  };
}

/** 고치기: 검수 대상 8칸은 상세가 아니라 manage.form으로 채운다 (공개본으로 채우면 대기 중인 수정본을 되돌린다) */
function draftOf(e: EventDetail): Draft {
  const f = e.manage?.form ?? e;
  return {
    title: e.title, kinds: e.kinds, genres: e.genres, startsAt: f.startsAt, endsAt: f.endsAt, weekly: e.weekly, region: f.region,
    placeName: f.placeName, address: f.address, paid: e.paid, applyMethod: f.applyMethod, onsiteAlso: f.onsiteAlso,
    externalUrl: f.externalUrl ?? '', externalClosesAt: e.externalClosesAt, description: e.description ?? '', lineup: e.lineup ?? '', eligibility: e.eligibility ?? '',
    notes: e.notes ?? '', instagramUrl: e.instagramUrl ?? '',
    source: e.source && { hostName: e.host.nickname ?? '', priceNote: e.source.priceNote ?? '', timeKnown: e.source.timeKnown },
  };
}

type Errors = Partial<Record<keyof Draft | 'posterIds' | 'form', string>>;
const FIRST_STEP: (keyof Errors)[] = ['posterIds', 'title', 'kinds', 'genres', 'startsAt', 'endsAt', 'weekly', 'region', 'placeName', 'address'];
const isUrl = (v: string) => /^https?:\/\/\S+$/i.test(v.trim());

function checkFirst(d: Draft): Errors {
  const e: Errors = {};
  if (!d.title.trim()) e.title = '이름을 적어 주세요';
  if (!d.kinds.length) e.kinds = '하나는 골라 주세요';
  const length = Date.parse(d.endsAt) - Date.parse(d.startsAt);
  // 끝을 모르는 행사는 서버가 다음 날 0시로 채운다
  if (d.source && d.source.timeKnown !== 'FULL') e.endsAt = undefined;
  else if (length <= 0) e.endsAt = '끝은 시작보다 뒤여야 해요';
  else if (d.weekly && length > DAY) e.endsAt = '매주 하는 수업은 하루 안에 끝나야 해요';
  else if (length > MAX_LENGTH) e.endsAt = '행사는 7일까지예요';
  const first = seoulDate(d.startsAt);
  if (d.weekly && !d.weekly.days.includes(weekdayOf(first))) e.weekly = '첫 수업 날의 요일이 들어 있어야 해요';
  else if (d.weekly?.until && (d.weekly.until < first || d.weekly.until > addDays(first, 365))) e.weekly = '마지막 수업일은 첫 수업부터 1년 안이어야 해요';
  if (!d.region) e.region = '지역을 골라 주세요';
  if (!d.placeName.trim()) e.placeName = '장소 이름을 적어 주세요';
  if (!d.address.trim()) e.address = '주소를 적어 주세요';
  return e;
}

function checkSecond(d: Draft): Errors {
  const e: Errors = {};
  if (d.source && !d.source.hostName.trim()) e.source = '주최 이름을 적어 주세요';
  if (d.source && d.applyMethod === 'IN_APP') e.applyMethod = '모은 행사는 앱 안에서 신청받지 않아요';
  if (d.paid === undefined) e.paid = '무료인지 유료인지 골라 주세요';
  if (!d.applyMethod) e.applyMethod = '신청 방식을 골라 주세요';
  if (d.applyMethod === 'EXTERNAL' && !isUrl(d.externalUrl)) e.externalUrl = 'http:// 또는 https://로 시작하는 주소를 넣어 주세요';
  if (d.applyMethod === 'EXTERNAL' && d.externalClosesAt && !d.weekly && Date.parse(d.externalClosesAt) > Date.parse(d.endsAt)) e.externalClosesAt = '신청 마감은 행사가 끝나기 전이어야 해요';
  if (d.instagramUrl.trim() && !isUrl(d.instagramUrl)) e.instagramUrl = 'http:// 또는 https://로 시작하는 주소를 넣어 주세요';
  return e;
}

const uploadPoster = (photo: PickedPhoto) => uploadPhoto(photo, 'EVENT');

/**
 * S-24 · S-25 행사 등록 · 수정이 함께 쓰는 두 단계 폼. 임시저장은 없고, 나가려 하면 묻는다.
 * onSubmit은 저장한 뒤 화면을 옮길 함수를 돌려준다. 실패하면 던진다 (쓴 내용은 남는다)
 */
export function EventForm({
  tab: picked = 'event',
  heading,
  event,
  clubs,
  hostClubId,
  submitLabel,
  note,
  limited = false,
  onSubmit,
}: {
  /** 만들 때 고른 갈래. 고칠 때는 행사의 유형을 따른다 */
  tab?: EventTab;
  heading: string;
  /** 고치기면 지금 행사 */
  event?: EventDetail;
  /** 주최로 고를 수 있는 동아리 (만들 때만) */
  clubs?: { clubId: string; name: string }[];
  hostClubId?: string;
  submitLabel: string;
  note: string;
  /** 만들기를 꺼 둔 때라 일시 · 장소 · 신청 방식만 바꾼다. 나머지는 글로만 보이거나 숨기고, 있던 값을 그대로 보낸다 */
  limited?: boolean;
  onSubmit: (body: EventBody, hostClubId?: string) => Promise<() => void>;
}) {
  const [draft, setDraft] = useState<Draft>(() => (event ? draftOf(event) : blank(picked, hostClubId)));
  const tab: EventTab = event ? (isClass(event.kinds) ? 'class' : 'event') : picked;
  const lesson = tab === 'class';
  // 워크샵이 딸린 배틀처럼 두 갈래에 걸친 행사는 모두 보인다
  const kinds = (event?.kinds.every((k) => TAB_KINDS[tab].includes(k)) ?? true) ? TAB_KINDS[tab] : kindCodes;
  const posters = usePhotos(event?.posters, uploadPoster);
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
    // 첫 수업을 옮기면 그 요일로. 요일이 여럿이면 더하기만 한다
    if (draft.weekly && !limited) {
      const day = weekdayOf(seoulDate(startsAt));
      const { days } = draft.weekly;
      set('weekly', { ...draft.weekly, days: days.length > 1 ? [...new Set([...days, day])] : [day] });
    }
    if (length > 0) set('endsAt', isoAt(Date.parse(startsAt) + length));
  };

  const goNext = () => {
    const found = checkFirst(draft);
    // 이미 시작한 행사는 설명만 고칠 수 있으므로 일시를 바꿨을 때만 본다 (서버 규칙과 같음)
    if (!draft.source && draft.startsAt !== (event ? draftOf(event).startsAt : undefined) && Date.parse(draft.startsAt) <= Date.now()) {
      found.startsAt = '지난 일시로는 등록할 수 없어요';
    }
    setErrors(found);
    if (Object.values(found).every((v) => v === undefined)) go(2);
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

  return (
    <Screen
      bar
      footer={
        scroll.typing ? undefined : step === 1 ? (
          <Button label={lesson ? '다음, 주최와 수강료' : '다음, 주최와 참가비'} onPress={goNext} />
        ) : (
          <>
            <ErrorText>{errors.form}</ErrorText>
            <Button label={posters.pending ? '포스터를 올리는 중이에요' : submitLabel} onPress={submit} busy={busy} disabled={posters.pending} />
          </>
        )
      }
    >
      <Header title={heading} right={<HeaderNote>{`${step} / 2`}</HeaderNote>} onBack={step === 2 ? () => go(1) : goBack} />
      <ScrollView {...scroll.scrollProps} keyboardDismissMode="on-drag" contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }} keyboardShouldPersistTaps="handled">
        {step === 1 ? (
          <>
            {limited ? (
              <Note>지금은 일시, 장소, 신청 방식만 바꿀 수 있어요. 다른 내용을 바꿔야 하면 SCENE에 문의해 주세요.</Note>
            ) : (
              <>
                <PhotoField photos={posters} name="포스터" note="첫 장이 대표 포스터예요" />
                <ErrorText>{errors.posterIds}</ErrorText>
                {posters.items.length ? null : <Note>포스터 없이도 올릴 수 있어요. 나중에 수정에서 추가할 수 있어요.</Note>}
                <Field onFocus={scroll.onFocus} label={lesson ? '클래스명' : '행사명'} value={draft.title} onChangeText={(v) => set('title', v)} error={errors.title} maxLength={100} />
              </>
            )}
            <View>
              {limited ? (
                <>
                  <InfoRow label={lesson ? '클래스명' : '행사명'} value={draft.title} />
                  <InfoRow label={lesson ? '구분' : '형태'} value={draft.kinds.map((k) => EVENT_KINDS[k]).join(', ')} />
                  {draft.weekly ? <InfoRow label="매주" value={WEEKDAYS.filter((d) => draft.weekly!.days.includes(d.value)).map((d) => d.label).join(', ')} /> : null}
                  <ErrorText>{errors.weekly}</ErrorText>
                </>
              ) : (
                <>
                  <PickRow label={lesson ? '구분' : '형태'} multiple options={kinds.map((value) => ({ value, label: EVENT_KINDS[value] }))} selected={draft.kinds} onPick={(k) => set('kinds', toggled(draft.kinds, k))} error={errors.kinds} />
                  <PickRow label="장르" placeholder="선택" multiple options={EVENT_GENRE_OPTIONS} selected={draft.genres} onPick={(g) => set('genres', toggled(draft.genres, g))} error={errors.genres} />
                </>
              )}
              {draft.source ? <PickRow label="아는 시각" options={TIMES} selected={[draft.source.timeKnown]} onPick={(timeKnown) => set('source', { ...draft.source!, timeKnown })} /> : null}
              <DateTimeField label={draft.weekly ? '첫 수업' : '시작'} value={draft.startsAt} onChange={setStart} error={errors.startsAt} />
              {draft.source && draft.source.timeKnown !== 'FULL' ? null : <DateTimeField label="끝" value={draft.endsAt} onChange={(v) => set('endsAt', v)} error={errors.endsAt} minDate={seoulDate(draft.startsAt)} />}
              {!limited && (lesson || draft.weekly) ? (
                <>
                  <SwitchRow label="매주 하는 수업이에요" value={!!draft.weekly} onChange={(on) => set('weekly', on ? { days: [weekdayOf(seoulDate(draft.startsAt))] } : undefined)} />
                  {draft.weekly ? (
                    <>
                      <PickRow label="요일" multiple options={WEEKDAYS} selected={draft.weekly.days} onPick={(day) => set('weekly', { ...draft.weekly!, days: toggled(draft.weekly!.days, day) })} />
                      <SwitchRow label="마지막 수업일이 있어요" value={!!draft.weekly.until} onChange={(on) => set('weekly', { ...draft.weekly!, until: on ? addDays(seoulDate(draft.startsAt), 28) : undefined })} />
                      {draft.weekly.until ? <DateTimeField dateOnly label="마지막 수업일" value={toIso(draft.weekly.until, 12)} minDate={seoulDate(draft.startsAt)} onChange={(v) => set('weekly', { ...draft.weekly!, until: seoulDate(v) })} /> : null}
                    </>
                  ) : null}
                  <ErrorText>{errors.weekly}</ErrorText>
                </>
              ) : null}
              <PickRow label="지역" options={REGION_OPTIONS} selected={draft.region ? [draft.region] : []} onPick={(r) => set('region', r)} error={errors.region} />
            </View>
            {draft.weekly && !draft.weekly.until ? <Note>마지막 수업일이 없으면 첫 수업부터 12주 동안 보여요</Note> : null}
            {deviceIsNotSeoul() ? <Note>시각은 모두 서울 시각이에요</Note> : null}
            <Field onFocus={scroll.onFocus} label="장소 이름" placeholder="예: 홍대 연습실 B1" value={draft.placeName} onChangeText={(v) => set('placeName', v)} error={errors.placeName} maxLength={100} />
            <Field onFocus={scroll.onFocus} label="주소" placeholder="지도에서 찾을 수 있는 주소" value={draft.address} onChangeText={(v) => set('address', v)} error={errors.address} maxLength={200} />
          </>
        ) : (
          <>
            {draft.source ? (
              <>
                <Field onFocus={scroll.onFocus} label="주최 이름" value={draft.source.hostName} onChangeText={(hostName) => set('source', { ...draft.source!, hostName })} error={errors.source} maxLength={100} />
                <Field onFocus={scroll.onFocus} label="가격 글 (선택)" placeholder="예: 참가 2만원, 관람 1만원" value={draft.source.priceNote} onChangeText={(priceNote) => set('source', { ...draft.source!, priceNote })} maxLength={100} />
              </>
            ) : null}
            <View>
              {clubs?.length ? (
                <PickRow
                  label="주최"
                  options={[{ value: '', label: '개인 명의' }, ...clubs.map((c) => ({ value: c.clubId, label: c.name }))]}
                  selected={[draft.hostClubId ?? '']}
                  onPick={(id) => set('hostClubId', id || undefined)}
                />
              ) : null}
              {limited ? <InfoRow label={lesson ? '수강료' : '참가비'} value={draft.paid ? '유료' : '무료'} /> : <PickRow label={lesson ? '수강료' : '참가비'} options={FEES} selected={draft.paid === undefined ? [] : [draft.paid ? 'PAID' : 'FREE']} onPick={(v) => set('paid', v === 'PAID')} error={errors.paid} />}
              <PickRow label="신청 방식" options={METHODS} selected={draft.applyMethod ? [draft.applyMethod] : []} onPick={(m) => set('applyMethod', m)} error={errors.applyMethod} />
              {draft.applyMethod && draft.applyMethod !== 'ONSITE' ? <SwitchRow label="현장에서도 신청할 수 있어요" value={draft.onsiteAlso} onChange={(v) => set('onsiteAlso', v)} /> : null}
            </View>
            {draft.applyMethod === 'IN_APP' ? <Note>{event ? '신청 종류와 질문은 행사 관리의 신청 양식에서 정해요.' : '등록한 다음 신청 종류와 질문을 정해요.'}</Note> : null}
            {draft.applyMethod === 'EXTERNAL' ? (
              <>
                <Field onFocus={scroll.onFocus} label="신청 링크" placeholder="https://" value={draft.externalUrl} onChangeText={(v) => set('externalUrl', v)} error={errors.externalUrl} maxLength={500} autoCapitalize="none" autoCorrect={false} keyboardType="url" />
                <View>
                  <SwitchRow label="신청 마감이 있어요" value={!!draft.externalClosesAt} onChange={(on) => set('externalClosesAt', on ? draft.startsAt : undefined)} />
                  {draft.externalClosesAt ? <DateTimeField label="신청 마감" value={draft.externalClosesAt} onChange={(v) => set('externalClosesAt', v)} error={errors.externalClosesAt} /> : null}
                </View>
              </>
            ) : null}
            {limited ? null : (
              <>
                <Field onFocus={scroll.onFocus} label="설명 (선택)" placeholder={lesson ? '수업 소개를 적어주세요' : '행사 소개를 적어주세요'} value={draft.description} onChangeText={(v) => set('description', v)} error={errors.description} maxLength={5000} multiline />
                <Field onFocus={scroll.onFocus} label={lesson ? '강사 (선택)' : '라인업 (선택)'} placeholder={lesson ? '강사: 이름 (소속)' : 'JUDGE: 이름 (소속), 이름\nDJ: 이름'} value={draft.lineup} onChangeText={(v) => set('lineup', v)} error={errors.lineup} maxLength={3000} multiline />
                <Field onFocus={scroll.onFocus} label="참가 자격 (선택)" value={draft.eligibility} onChangeText={(v) => set('eligibility', v)} error={errors.eligibility} maxLength={3000} multiline />
                <Field onFocus={scroll.onFocus} label="안내 (선택)" placeholder="현장 가격, 환불, 준비물" value={draft.notes} onChangeText={(v) => set('notes', v)} error={errors.notes} maxLength={3000} multiline />
                <Field onFocus={scroll.onFocus} label="인스타그램 링크 (선택)" placeholder="https://" value={draft.instagramUrl} onChangeText={(v) => set('instagramUrl', v)} error={errors.instagramUrl} maxLength={300} autoCapitalize="none" autoCorrect={false} keyboardType="url" />
              </>
            )}
            <Note>{note}</Note>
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
    kinds: d.kinds,
    genres: d.genres,
    startsAt: d.startsAt,
    endsAt: d.endsAt,
    weekly: d.weekly,
    region: d.region!,
    placeName: d.placeName.trim(),
    address: d.address.trim(),
    paid: d.paid!,
    applyMethod: d.applyMethod!,
    // 현장 접수만인 행사에는 '현장도 가능'을, 외부 신청이 아니면 링크를 보내지 않는다 (서버 400)
    onsiteAlso: d.applyMethod !== 'ONSITE' && d.onsiteAlso,
    externalUrl: d.applyMethod === 'EXTERNAL' ? text(d.externalUrl) : undefined,
    externalClosesAt: d.applyMethod === 'EXTERNAL' ? d.externalClosesAt : undefined,
    posterIds,
    description: text(d.description),
    lineup: text(d.lineup),
    eligibility: text(d.eligibility),
    notes: text(d.notes),
    instagramUrl: text(d.instagramUrl),
    source: d.source && { hostName: d.source.hostName.trim(), priceNote: text(d.source.priceNote), timeKnown: d.source.timeKnown },
  };
}
