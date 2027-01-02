import { useCallback, useState } from 'react';
import { ScrollView, View } from 'react-native';
import { PhotoField, usePhotos } from '../PhotoField';
import { ApiError, messageOf } from '../api/errors';
import { DateTimeField } from '../event/DateTimeField';
import { uploadPhoto, type PickedPhoto } from '../photo';
import { addDays, seoulDate, seoulHour, seoulMinute, toIso, todaySeoul } from '../reservation/seoul';
import { Button, ChipGroup, ErrorText, Field, Header, Label, Note, Screen, SwitchRow } from '../ui/kit';
import { useFormScroll } from '../ui/keyboard';
import { useConfirmLeave } from '../ui/leave';
import { space } from '../ui/tokens';
import { usePostCategories, type NewPost, type PostDetail } from './api';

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
  /** 동아리가 정한 카테고리. 빈 글자면 일반 */
  category: string;
};

const MAX_PINNED = 3;
const NOTICE = 'NOTICE';
const MAX_DAYS = 31;
const MAX_LENGTH = MAX_DAYS * 24 * 3600_000;

function blank(notice: boolean): Draft {
  const day = addDays(todaySeoul(), 1);
  return { title: '', body: '', notice, pinned: false, scheduled: false, allDay: false, startsAt: toIso(day, 19), endsAt: toIso(day, 21), hasEnd: false, place: '', category: '' };
}

function draftOf(p: PostDetail): Draft {
  const base = { ...blank(p.kind === 'NOTICE'), title: p.title, body: p.body, pinned: p.pinned, category: p.category?.categoryId ?? '' };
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

type Errors = Partial<Record<'title' | 'body' | 'endsAt' | 'place' | 'category' | 'form', string>>;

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
 * S-39 글쓰기 · 고치기. 공지인지는 쓸 때만 고르고, 고정은 고칠 때도 바꾼다. 일정은 공지에만 붙는다.
 * onSubmit은 저장한 뒤 화면을 옮길 함수를 돌려준다. 실패하면 던진다 (쓴 내용은 남는다)
 */
export function PostForm({
  clubId,
  heading,
  submitLabel,
  post,
  canPost = false,
  canNotice = false,
  pinnedCount,
  onSubmit,
}: {
  clubId: string;
  heading: string;
  submitLabel: string;
  /** 고치기면 지금 글 */
  post?: PostDetail;
  canPost?: boolean;
  canNotice?: boolean;
  /** 지금 고정된 공지 수. 모르면 비움 */
  pinnedCount?: number;
  onSubmit: (body: NewPost) => Promise<() => void>;
}) {
  // 공지만 쓸 수 있으면 공지로 연다
  const [draft, setDraft] = useState<Draft>(() => (post ? draftOf(post) : blank(!canPost)));
  const [errors, setErrors] = useState<Errors>({});
  const [busy, setBusy] = useState(false);
  const [dirty, setDirty] = useState(false);
  const scroll = useFormScroll();
  const categories = usePostCategories(clubId);
  // 바꿨을 때만 보낸다: 그 사이 지워진 카테고리의 글도 그대로 저장된다 (서버에서 이미 일반이 됐다)
  const firstCategory = post?.category?.categoryId ?? '';
  const upload = useCallback((photo: PickedPhoto) => uploadPhoto(photo, 'CLUB_POST', clubId), [clubId]);
  const photos = usePhotos(post?.photos, upload);
  const photoKeys = photos.items.map((p) => p.key).join();
  const [firstPhotos] = useState(photoKeys);
  const leave = useConfirmLeave(dirty || photoKeys !== firstPhotos);

  const kinds = [
    ...(!post && canNotice ? [{ value: NOTICE, label: '공지' }] : []),
    ...(post || canPost ? [{ value: '', label: '일반' }, ...(categories.data?.items ?? []).map((c) => ({ value: c.categoryId, label: c.name }))] : []),
  ];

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
      leave(await onSubmit({ kind: draft.notice ? 'NOTICE' : 'POST', title: draft.title.trim(), body: draft.body.trim(), pinned, schedule: scheduleOf(draft), photoIds: photos.ids, category: draft.notice || draft.category === firstCategory ? undefined : { categoryId: draft.category || undefined } }));
    } catch (e) {
      const next: Errors = {};
      if (e instanceof ApiError) {
        next.title = e.fieldError('title');
        next.body = e.fieldError('body');
        next.place = e.fieldError('schedule.place');
        if (e.code === 'POST_CATEGORY_NOT_FOUND') {
          // 쓰는 사이 지워진 카테고리: 일반으로 돌리고 다시 고르게 한다
          next.category = '고른 카테고리가 지워졌어요. 다시 골라 주세요.';
          setDraft((d) => ({ ...d, category: '' }));
          void categories.refetch();
        }
      }
      if (!next.title && !next.body && !next.place && !next.category) next.form = messageOf(e);
      setErrors(next);
    } finally {
      setBusy(false);
    }
  };

  return (
    <Screen
      narrow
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
      <ScrollView {...scroll.scrollProps} keyboardDismissMode="on-drag" keyboardShouldPersistTaps="handled" contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        {/* 공지는 쓸 때만 고른다. 공지를 고칠 때는 바꿀 것이 없다 */}
        {post?.kind === 'NOTICE' ? null : (
          <View style={{ gap: space.sm }}>
            <Label>카테고리</Label>
            <ChipGroup
              options={kinds}
              selected={[draft.notice ? NOTICE : draft.category]}
              onPick={(k) => set(k === NOTICE ? { notice: true } : { notice: false, category: k })}
            />
            <ErrorText>{errors.category}</ErrorText>
            {post || canNotice ? null : <Note>공지는 운영진만 쓸 수 있어요.</Note>}
            {!post && draft.notice ? <Note>공지는 부원 모두에게 알림이 가요.</Note> : null}
          </View>
        )}
        <Field onFocus={scroll.onFocus} label="제목" value={draft.title} onChangeText={(title) => set({ title })} error={errors.title} maxLength={100} />
        <Field onFocus={scroll.onFocus} label="본문" value={draft.body} onChangeText={(body) => set({ body })} error={errors.body} maxLength={5000} multiline />
        <PhotoField low photos={photos} name="사진" />
        <View>
          {draft.notice ? (
            <>
              {!post?.pinned && (pinnedCount ?? 0) >= MAX_PINNED ? (
                <Note>{`고정 공지가 ${MAX_PINNED}개라 더 고정할 수 없어요. 하나를 풀면 고정할 수 있어요.`}</Note>
              ) : (
                <SwitchRow label="공지로 고정하기" sub={pinnedCount === undefined ? `${MAX_PINNED}개까지 고정할 수 있어요` : `${MAX_PINNED}개 가운데 ${pinnedCount}개를 고정했어요`} value={draft.pinned} onChange={(pinned) => set({ pinned })} />
              )}
              <SwitchRow label="일정 첨부하기" sub="다가오는 일정에도 함께 보여요" value={draft.scheduled} onChange={(scheduled) => set({ scheduled })} />
              {draft.scheduled ? (
                <>
                  <SwitchRow label="종일" value={draft.allDay} onChange={(allDay) => set({ allDay })} />
                  <DateTimeField label={draft.allDay ? '첫날' : '시작'} dateOnly={draft.allDay} value={draft.startsAt} onChange={setStart} />
                  {draft.allDay ? null : <SwitchRow label="끝나는 시각도 넣기" value={draft.hasEnd} onChange={(hasEnd) => set({ hasEnd })} />}
                  {draft.allDay || draft.hasEnd ? (
                    <DateTimeField label={draft.allDay ? '마지막 날' : '끝'} dateOnly={draft.allDay} value={draft.endsAt} minDate={seoulDate(draft.startsAt)} onChange={(endsAt) => set({ endsAt })} error={errors.endsAt} />
                  ) : null}
                </>
              ) : null}
            </>
          ) : null}
        </View>
        {draft.notice && draft.scheduled ? (
          <>
            <Field onFocus={scroll.onFocus} label="장소 (선택)" value={draft.place} onChangeText={(place) => set({ place })} error={errors.place} maxLength={50} />
            {post ? <Note>날짜나 시각을 바꾸면 부원 모두에게 알림이 가요</Note> : null}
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
