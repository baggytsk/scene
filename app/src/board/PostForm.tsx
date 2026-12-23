import { useCallback, useState } from 'react';
import { ScrollView, View } from 'react-native';
import { PhotoField, usePhotos } from '../PhotoField';
import { ApiError, messageOf } from '../api/errors';
import { DateTimeField } from '../event/DateTimeField';
import { uploadPhoto, type PickedPhoto } from '../photo';
import { addDays, seoulDate, seoulHour, seoulMinute, toIso, todaySeoul } from '../reservation/seoul';
import { Button, Check, ErrorText, Field, Header, Screen, Sub } from '../ui/kit';
import { useFormScroll } from '../ui/keyboard';
import { useConfirmLeave } from '../ui/leave';
import { space } from '../ui/tokens';
import type { NewPost, PostDetail } from './api';

type Draft = {
  title: string;
  body: string;
  notice: boolean;
  pinned: boolean;
  scheduled: boolean;
  allDay: boolean;
  /** 종일이면 날짜만 쓴다. 끝은 마지막 날 (서버로 보낼 때 다음 날 0시로 바꾼다) */
  startsAt: string;
  endsAt: string;
  hasEnd: boolean;
  place: string;
};

const MAX_DAYS = 31;
const MAX_LENGTH = MAX_DAYS * 24 * 3600_000;

function blank(notice: boolean): Draft {
  const day = addDays(todaySeoul(), 1);
  return { title: '', body: '', notice, pinned: false, scheduled: false, allDay: false, startsAt: toIso(day, 19), endsAt: toIso(day, 21), hasEnd: false, place: '' };
}

function draftOf(p: PostDetail): Draft {
  const base = { ...blank(p.kind === 'NOTICE'), title: p.title, body: p.body, pinned: p.pinned };
  const s = p.schedule;
  if (!s) return base;
  const first = seoulDate(s.startsAt);
  const shared = { ...base, scheduled: true, allDay: s.allDay, hasEnd: !!s.endsAt, place: s.place ?? '' };
  // 종일을 끄면 저녁 두 시간에서 시작하게 시각을 채워 둔다
  return s.allDay
    ? { ...shared, startsAt: toIso(first, 19), endsAt: toIso(s.endsAt ? addDays(seoulDate(s.endsAt), -1) : first, 21) }
    : { ...shared, startsAt: s.startsAt, endsAt: s.endsAt ?? isoAt(Date.parse(s.startsAt) + 2 * 3600_000) };
}

/** 서버로 보낼 일정. 종일은 둘 다 서울 0시, 끝은 마지막 날 다음 날 */
function scheduleOf(d: Draft): NewPost['schedule'] {
  if (!d.notice || !d.scheduled) return undefined;
  const place = d.place.trim() || undefined;
  if (d.allDay) {
    return { allDay: true, startsAt: toIso(seoulDate(d.startsAt), 0), endsAt: toIso(addDays(seoulDate(d.endsAt), 1), 0), place };
  }
  return { allDay: false, startsAt: d.startsAt, endsAt: d.hasEnd ? d.endsAt : undefined, place };
}

type Errors = Partial<Record<'title' | 'body' | 'endsAt' | 'place' | 'form', string>>;

function check(d: Draft): Errors {
  const e: Errors = {};
  if (!d.title.trim()) e.title = '제목을 적어 주세요';
  if (!d.body.trim()) e.body = '본문을 적어 주세요';
  const s = scheduleOf(d);
  if (s?.endsAt) {
    const length = Date.parse(s.endsAt) - Date.parse(s.startsAt);
    if (length <= 0) e.endsAt = '끝은 시작보다 뒤여야 해요';
    else if (length > MAX_LENGTH) e.endsAt = `일정은 ${MAX_DAYS}일까지예요`;
  }
  return e;
}

/**
 * S-39 글쓰기 · 고치기. 공지 · 고정은 쓸 때만 고르고, 일정은 공지에만 붙는다.
 * onSubmit은 저장한 뒤 화면을 옮길 함수를 돌려준다. 실패하면 던진다 (쓴 내용은 남는다)
 */
export function PostForm({
  clubId,
  heading,
  submitLabel,
  post,
  canPost = false,
  canNotice = false,
  pinFull = false,
  onSubmit,
}: {
  clubId: string;
  heading: string;
  submitLabel: string;
  /** 고치기면 지금 글 */
  post?: PostDetail;
  canPost?: boolean;
  canNotice?: boolean;
  /** 고정 공지가 이미 3개 */
  pinFull?: boolean;
  onSubmit: (body: NewPost) => Promise<() => void>;
}) {
  // 공지만 쓸 수 있으면 공지로 연다
  const [draft, setDraft] = useState<Draft>(() => (post ? draftOf(post) : blank(!canPost)));
  const [errors, setErrors] = useState<Errors>({});
  const [busy, setBusy] = useState(false);
  const [dirty, setDirty] = useState(false);
  const scroll = useFormScroll();
  const upload = useCallback((photo: PickedPhoto) => uploadPhoto(photo, 'CLUB_POST', clubId), [clubId]);
  const photos = usePhotos(post?.photos, upload);
  const photoKeys = photos.items.map((p) => p.key).join();
  const [firstPhotos] = useState(photoKeys);
  const leave = useConfirmLeave(dirty || photoKeys !== firstPhotos);

  const set = (change: Partial<Draft>) => {
    setDirty(true);
    setDraft((d) => ({ ...d, ...change }));
    const cleared = Object.fromEntries(Object.keys(change).map((k) => [k, undefined]));
    setErrors((e) => ({ ...e, ...cleared, endsAt: undefined, form: undefined }));
  };
  /** 시작을 옮기면 길이를 지켜 끝도 옮긴다 */
  const setStart = (startsAt: string) => {
    const length = Date.parse(draft.endsAt) - Date.parse(draft.startsAt);
    set({ startsAt, endsAt: length > 0 ? isoAt(Date.parse(startsAt) + length) : draft.endsAt });
  };

  const submit = async () => {
    const found = check(draft);
    if (photos.failed) found.form = '올리지 못한 사진이 있어요. 다시 올리거나 빼 주세요.';
    setErrors(found);
    if (Object.keys(found).length > 0) {
      if (found.title || found.body) scroll.toTop(true);
      return;
    }
    setBusy(true);
    try {
      const pinned = draft.notice && draft.pinned;
      leave(await onSubmit({ kind: draft.notice ? 'NOTICE' : 'POST', title: draft.title.trim(), body: draft.body.trim(), pinned, schedule: scheduleOf(draft), photoIds: photos.ids }));
    } catch (e) {
      const next: Errors = {};
      if (e instanceof ApiError) {
        next.title = e.fieldError('title');
        next.body = e.fieldError('body');
        next.place = e.fieldError('schedule.place');
      }
      if (!next.title && !next.body && !next.place) next.form = messageOf(e);
      setErrors(next);
    } finally {
      setBusy(false);
    }
  };

  return (
    <Screen
      footer={
        scroll.typing ? undefined : (
          <>
            <ErrorText>{errors.form}</ErrorText>
            <Button label={photos.pending ? '사진을 올리는 중이에요' : submitLabel} onPress={submit} busy={busy} disabled={photos.pending} />
          </>
        )
      }
    >
      <Header title={heading} />
      <ScrollView {...scroll.scrollProps} keyboardDismissMode="on-drag" keyboardShouldPersistTaps="handled" contentContainerStyle={{ gap: space.xl, paddingBottom: space.xxl }}>
        <Field onFocus={scroll.onFocus} label="제목" value={draft.title} onChangeText={(title) => set({ title })} error={errors.title} maxLength={100} />
        <Field onFocus={scroll.onFocus} label="본문" value={draft.body} onChangeText={(body) => set({ body })} error={errors.body} maxLength={5000} multiline />
        <PhotoField photos={photos} name="사진" />
        {!post && canNotice ? (
          <View style={{ gap: space.xs }}>
            {canPost ? <Check label="공지로 올리기" checked={draft.notice} onToggle={() => set({ notice: !draft.notice })} /> : null}
            <Sub>공지는 부원 모두에게 알림이 가요</Sub>
          </View>
        ) : null}
        {draft.notice ? (
          <>
            {post ? null : pinFull ? (
              <Sub>고정 공지가 3개라 더 고정할 수 없어요. 하나를 풀면 고정할 수 있어요.</Sub>
            ) : (
              <Check label="목록 맨 위에 고정" checked={draft.pinned} onToggle={() => set({ pinned: !draft.pinned })} />
            )}
            <Check label="일정 넣기" checked={draft.scheduled} onToggle={() => set({ scheduled: !draft.scheduled })} />
            {draft.scheduled ? (
              <>
                <Check label="종일" checked={draft.allDay} onToggle={() => set({ allDay: !draft.allDay })} />
                <DateTimeField label={draft.allDay ? '첫날' : '시작'} dateOnly={draft.allDay} value={draft.startsAt} onChange={setStart} />
                {draft.allDay ? null : <Check label="끝나는 시각도 넣기" checked={draft.hasEnd} onToggle={() => set({ hasEnd: !draft.hasEnd })} />}
                {draft.allDay || draft.hasEnd ? (
                  <DateTimeField label={draft.allDay ? '마지막 날' : '끝'} dateOnly={draft.allDay} value={draft.endsAt} minDate={seoulDate(draft.startsAt)} onChange={(endsAt) => set({ endsAt })} error={errors.endsAt} />
                ) : null}
                <Field onFocus={scroll.onFocus} label="장소 (선택)" value={draft.place} onChangeText={(place) => set({ place })} error={errors.place} maxLength={50} />
                {post ? <Sub>날짜나 시각을 바꾸면 부원 모두에게 알림이 가요</Sub> : null}
              </>
            ) : null}
          </>
        ) : null}
      </ScrollView>
    </Screen>
  );
}

/** ms → 서울 분 단위 ISO */
function isoAt(ms: number): string {
  const iso = new Date(ms).toISOString();
  return toIso(seoulDate(iso), seoulHour(iso), seoulMinute(iso));
}
