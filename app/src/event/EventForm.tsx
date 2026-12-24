import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { PhotoField, usePhotos } from '../PhotoField';
import { uploadPhoto, type PickedPhoto } from '../photo';
import { ApiError, messageOf } from '../api/errors';
import { GENRE_OPTIONS, REGION_OPTIONS, type Genre, type Region } from '../club/codes';
import { addDays, deviceIsNotSeoul, seoulDate, seoulHour, seoulMinute, toIso, todaySeoul } from '../reservation/seoul';
import { Button, ErrorText, Field, Header, HeaderNote, Note, PickRow, Screen, SwitchRow, goBack } from '../ui/kit';
import { useFormScroll } from '../ui/keyboard';
import { useConfirmLeave } from '../ui/leave';
import { space } from '../ui/tokens';
import type { EventBody, EventDetail } from './api';
import { APPLY_METHODS, EVENT_KINDS, applyMethods, kindCodes, type ApplyMethod, type EventKind } from './codes';
import { DateTimeField } from './DateTimeField';
import { toggled } from './filter';

const KINDS = kindCodes.map((value) => ({ value, label: EVENT_KINDS[value] }));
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
    externalUrl: f.externalUrl ?? '', externalClosesAt: e.externalClosesAt, description: e.description ?? '', lineup: e.lineup ?? '', eligibility: e.eligibility ?? '',
    notes: e.notes ?? '', instagramUrl: e.instagramUrl ?? '',
    source: e.source && { hostName: e.host.nickname ?? '', priceNote: e.source.priceNote ?? '', timeKnown: e.source.timeKnown },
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
  // 끝을 모르는 행사는 서버가 다음 날 0시로 채운다
  if (d.source && d.source.timeKnown !== 'FULL') e.endsAt = undefined;
  else if (length <= 0) e.endsAt = '끝은 시작보다 뒤여야 해요';
  else if (length > MAX_LENGTH) e.endsAt = '행사는 7일까지예요';
  if (!d.region) e.region = '지역을 골라 주세요';
  if (!d.placeName.trim()) e.placeName = '장소 이름을 적어 주세요';
  if (!d.address.trim()) e.address = '주소를 적어 주세요';
  return e;
}

function checkSecond(d: Draft): Errors {
  const e: Errors = {};
  if (d.source && !d.source.hostName.trim()) e.source = '주최 이름을 적어 주세요';
  if (d.source && d.applyMethod === 'IN_APP') e.applyMethod = '모은 행사는 앱 안에서 신청받지 않아요';
  if (d.paid === undefined) e.paid = '참가비를 골라 주세요';
  if (!d.applyMethod) e.applyMethod = '신청 방식을 골라 주세요';
  if (d.applyMethod === 'EXTERNAL' && !isUrl(d.externalUrl)) e.externalUrl = 'http:// 또는 https://로 시작하는 주소를 넣어 주세요';
  if (d.applyMethod === 'EXTERNAL' && d.externalClosesAt && Date.parse(d.externalClosesAt) > Date.parse(d.endsAt)) e.externalClosesAt = '신청 마감은 행사가 끝나기 전이어야 해요';
  if (d.instagramUrl.trim() && !isUrl(d.instagramUrl)) e.instagramUrl = 'http:// 또는 https://로 시작하는 주소를 넣어 주세요';
  return e;
}

const uploadPoster = (photo: PickedPhoto) => uploadPhoto(photo, 'EVENT');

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
      footer={
        scroll.typing ? undefined : step === 1 ? (
          <Button label="다음, 주최와 참가비" onPress={goNext} />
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
            <PhotoField photos={posters} name="포스터" note="첫 장이 대표 포스터예요" />
            <ErrorText>{errors.posterIds}</ErrorText>
            {posters.items.length ? null : <Note>포스터가 없으면 행사명 첫 글자가 적힌 기본 이미지로 보여요. 나중에 수정에서 추가할 수 있어요.</Note>}
            <Field onFocus={scroll.onFocus} label="행사명" value={draft.title} onChangeText={(v) => set('title', v)} error={errors.title} maxLength={100} />
            <View>
              <PickRow label="형태" options={KINDS} selected={draft.kind ? [draft.kind] : []} onPick={(k) => set('kind', k)} error={errors.kind} />
              <PickRow label="장르" placeholder="선택" multiple options={GENRE_OPTIONS} selected={draft.genres} onPick={(g) => set('genres', toggled(draft.genres, g))} error={errors.genres} />
              {draft.source ? <PickRow label="아는 시각" options={TIMES} selected={[draft.source.timeKnown]} onPick={(timeKnown) => set('source', { ...draft.source!, timeKnown })} /> : null}
              <DateTimeField label="시작" value={draft.startsAt} onChange={setStart} error={errors.startsAt} />
              {draft.source && draft.source.timeKnown !== 'FULL' ? null : <DateTimeField label="끝" value={draft.endsAt} onChange={(v) => set('endsAt', v)} error={errors.endsAt} minDate={seoulDate(draft.startsAt)} />}
              <PickRow label="지역" options={REGION_OPTIONS} selected={draft.region ? [draft.region] : []} onPick={(r) => set('region', r)} error={errors.region} />
            </View>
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
              <PickRow label="참가비" options={FEES} selected={draft.paid === undefined ? [] : [draft.paid ? 'PAID' : 'FREE']} onPick={(v) => set('paid', v === 'PAID')} error={errors.paid} />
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
            <Field onFocus={scroll.onFocus} label="설명 (선택)" placeholder="행사 소개를 적어주세요" value={draft.description} onChangeText={(v) => set('description', v)} error={errors.description} maxLength={5000} multiline />
            <Field onFocus={scroll.onFocus} label="라인업 (선택)" placeholder="저지, 게스트, DJ, MC" value={draft.lineup} onChangeText={(v) => set('lineup', v)} error={errors.lineup} maxLength={1000} multiline />
            <Field onFocus={scroll.onFocus} label="참가 자격 (선택)" value={draft.eligibility} onChangeText={(v) => set('eligibility', v)} error={errors.eligibility} maxLength={1000} multiline />
            <Field onFocus={scroll.onFocus} label="유의사항 (선택)" placeholder="현장 가격, 환불, 준비물" value={draft.notes} onChangeText={(v) => set('notes', v)} error={errors.notes} maxLength={1000} multiline />
            <Field onFocus={scroll.onFocus} label="인스타그램 링크 (선택)" placeholder="https://" value={draft.instagramUrl} onChangeText={(v) => set('instagramUrl', v)} error={errors.instagramUrl} maxLength={300} autoCapitalize="none" autoCorrect={false} keyboardType="url" />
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
