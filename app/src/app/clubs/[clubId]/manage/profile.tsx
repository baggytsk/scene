import { router } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../../api/errors';
import { profileOf, useKnowsNewFields, useUpdateClubProfile, type UpdateProfileRequest } from '../../../../club/api';
import { clubType, GENRE_OPTIONS, GENRES, REGION_OPTIONS } from '../../../../club/codes';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { PracticeTimes } from '../../../../club/PracticeTimes';
import { pickPhoto, uploadPhoto, type PickedPhoto } from '../../../../photo';
import { CoverField } from '../../../../CoverField';
import { MenuRow } from '../../../../ui/blocks';
import { Button, ChipGroup, ErrorText, Field, InfoRow, Note, PickRow, Section, SwitchRow } from '../../../../ui/kit';
import { useFormScroll } from '../../../../ui/keyboard';
import { space } from '../../../../ui/tokens';

/** 사진: 그대로 · 새로 고름 · 뺌 */
type Cover = { kind: 'keep' } | { kind: 'new'; photo: PickedPhoto } | { kind: 'none' };

/** 동아리 정보 수정. 통째로 바꾼다. 이름은 소유자가 따로 바꾸고, 학교 · 동아리와 크루 사이는 바꿀 수 없다 */
export default function EditClubProfile() {
  const { clubId, club, owner } = useManaged();
  const update = useUpdateClubProfile(clubId);
  /** 내가 고친 칸만. 나머지는 다시 읽혀도 서버 값을 따라간다 */
  const [draft, setDraft] = useState<Partial<Omit<UpdateProfileRequest, 'coverPhotoId'>>>({});
  const [cover, setCover] = useState<Cover>({ kind: 'keep' });
  const [errors, setErrors] = useState<{ intro?: string; form?: string }>({});
  const [busy, setBusy] = useState(false);
  const data = club.data;
  const knowsNew = useKnowsNewFields(clubId, owner);
  const scroll = useFormScroll();

  const edit = (next: typeof draft) => setDraft((d) => ({ ...d, ...next }));
  const saved = data && profileOf(data);
  const form = { ...saved, ...draft };
  const genres = form.genres ?? [];
  const keys = Object.keys(draft) as (keyof typeof draft)[];
  const plain = (v: unknown) => JSON.stringify(Array.isArray(v) && typeof v[0] === 'string' ? [...v].sort() : v || '');
  const dirty = cover.kind === 'new' || (cover.kind === 'none' && !!data?.coverPhoto) || keys.some((k) => plain(draft[k]) !== plain(saved?.[k]));

  const choosePhoto = async () => {
    try {
      const picked = await pickPhoto();
      if (picked) setCover({ kind: 'new', photo: picked });
    } catch {
      setErrors({ form: '사진을 불러오지 못했어요.' });
    }
  };

  const submit = async () => {
    if (!data) return;
    setBusy(true);
    setErrors({});
    try {
      const photo = cover.kind === 'new' ? await uploadPhoto(cover.photo, 'CLUB_COVER') : undefined;
      // 통째로 저장된다: 그사이 다른 운영진이 고친 칸을 덮지 않게 방금 읽은 값에 내가 고친 칸만 얹는다
      const { data: latest = data } = await club.refetch({ throwOnError: true });
      const now = profileOf(latest);
      await update.mutateAsync({ ...now, ...draft, intro: ('intro' in draft ? draft.intro : now.intro) || undefined, coverPhotoId: cover.kind === 'keep' ? now.coverPhotoId : photo });
      router.back();
    } catch (e) {
      const field = e instanceof ApiError ? e.fieldError('intro') : undefined;
      setErrors(field ? { intro: field } : { form: messageOf(e) });
    } finally {
      setBusy(false);
    }
  };

  const shown = cover.kind === 'new' ? cover.photo.uri : cover.kind === 'keep' ? data?.coverPhoto?.url : undefined;

  return (
    <ManageScreen form title="동아리 정보" club={club} need="CLUB_MANAGE" footer={<Button label="저장하기" onPress={submit} busy={busy} disabled={!dirty} />}>
      <ScrollView {...scroll.scrollProps} contentContainerStyle={{ gap: space.lg, paddingBottom: space.lg }} keyboardShouldPersistTaps="handled">
        <View>
          <CoverField uri={shown} onPress={choosePhoto} />
          {shown ? (
            <>
              <MenuRow icon="image" title="대표 사진 바꾸기" onPress={choosePhoto} />
              <MenuRow last danger icon="trash" title="대표 사진 삭제하기" onPress={() => setCover({ kind: 'none' })} />
            </>
          ) : (
            <View style={{ paddingTop: space.sm }}>
              <Note>사진이 없으면 동아리 이름부터 보여요.</Note>
            </View>
          )}
        </View>
        <View>
          <InfoRow label="이름" value={data?.name} onPress={owner && knowsNew ? () => router.push(`/clubs/${clubId}/manage/name`) : undefined} />
          {data?.school ? <InfoRow label="학교" value={data.school.name} /> : null}
          {data ? <InfoRow label="구분" value={clubType(data)} /> : null}
          {data?.type === 'CLUB' ? <InfoRow label="장르" value={GENRES.ALL} /> : null}
        </View>
        <Field label="소개 (선택)" value={form.intro ?? ''} onChangeText={(intro) => edit({ intro })} error={errors.intro} placeholder="500자까지" maxLength={500} multiline onFocus={scroll.onFocus} />
        {data?.type === 'CREW' ? (
          <View>
            <Section title="장르, 하나만" />
            <ChipGroup options={GENRE_OPTIONS} selected={genres} onPick={(g) => edit({ genres: [g] })} />
          </View>
        ) : null}
        <View>
          <PickRow label="지역" options={REGION_OPTIONS} selected={form.region ? [form.region] : []} onPick={(region) => edit({ region })} />
          <SwitchRow label="모집 중으로 보여주기" sub="켜면 동아리 찾기에 모집 중으로 보여요" value={!!form.recruiting} onChange={(recruiting) => edit({ recruiting })} />
        </View>
        {/* 앞 서버는 정기 연습을 모른다 */}
        {form.practiceTimes ? <PracticeTimes value={form.practiceTimes} onChange={(practiceTimes) => edit({ practiceTimes })} /> : null}
        <Note>{`${owner ? '' : '이름은 소유자만 바꿀 수 있어요. '}학교, 그리고 동아리와 크루 사이는 바꿀 수 없어요. 바꿔야 하면 문의해 주세요.`}</Note>
        <ErrorText>{errors.form}</ErrorText>
      </ScrollView>
    </ManageScreen>
  );
}
