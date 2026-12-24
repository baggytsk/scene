import { router } from 'expo-router';
import { useEffect, useState } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../../api/errors';
import { useUpdateClubProfile } from '../../../../club/api';
import { GENRE_OPTIONS, REGION_OPTIONS, type Genre, type Region } from '../../../../club/codes';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { pickPhoto, uploadPhoto, type PickedPhoto } from '../../../../photo';
import { CoverField } from '../../../../CoverField';
import { Button, ChipGroup, ErrorText, Field, Note, PickRow, Section, SwitchRow } from '../../../../ui/kit';
import { useFormScroll } from '../../../../ui/keyboard';
import { space } from '../../../../ui/tokens';

/** 사진: 그대로 · 새로 고름 · 뺌 */
type Cover = { kind: 'keep' } | { kind: 'new'; photo: PickedPhoto } | { kind: 'none' };

/** 동아리 정보 수정. 통째로 바꾼다 (이름 · 학교 · 구분은 바꿀 수 없다) */
export default function EditClubProfile() {
  const { clubId, club } = useManaged();
  const update = useUpdateClubProfile(clubId);
  const [intro, setIntro] = useState('');
  const [recruiting, setRecruiting] = useState(true);
  const [genres, setGenres] = useState<Genre[]>([]);
  const [region, setRegion] = useState<Region>('SEOUL');
  const [cover, setCover] = useState<Cover>({ kind: 'keep' });
  const [errors, setErrors] = useState<{ intro?: string; form?: string }>({});
  const [busy, setBusy] = useState(false);
  const data = club.data;
  const scroll = useFormScroll();

  useEffect(() => {
    if (data) {
      setIntro(data.intro ?? '');
      setRecruiting(data.recruiting);
      setGenres(data.genres);
      setRegion(data.region);
    }
  }, [data]);

  const choosePhoto = async () => {
    try {
      const picked = await pickPhoto();
      if (picked) setCover({ kind: 'new', photo: picked });
    } catch {
      setErrors({ form: '사진을 불러오지 못했어요.' });
    }
  };

  const submit = async () => {
    setBusy(true);
    setErrors({});
    try {
      const coverPhotoId =
        cover.kind === 'new' ? await uploadPhoto(cover.photo, 'CLUB_COVER') : cover.kind === 'keep' ? data?.coverPhoto?.photoId : undefined;
      await update.mutateAsync({ intro: intro || undefined, recruiting, genres, region, coverPhotoId });
      router.back();
    } catch (e) {
      const field = e instanceof ApiError ? e.fieldError('intro') : undefined;
      setErrors(field ? { intro: field } : { form: messageOf(e) });
    } finally {
      setBusy(false);
    }
  };

  const toggleGenre = (g: Genre) => setGenres((list) => (list.includes(g) ? list.filter((x) => x !== g) : [...list, g]));
  const shown = cover.kind === 'new' ? cover.photo.uri : cover.kind === 'keep' ? data?.coverPhoto?.url : undefined;

  return (
    <ManageScreen title="동아리 정보" club={club} need="CLUB_MANAGE" footer={<Button label="저장하기" onPress={submit} busy={busy} />}>
      <ScrollView {...scroll.scrollProps} contentContainerStyle={{ gap: space.lg, paddingBottom: space.lg }} keyboardShouldPersistTaps="handled">
        <View>
          <CoverField uri={shown} onPress={choosePhoto} />
          {shown ? <Button variant="plain" label="사진 빼기" onPress={() => setCover({ kind: 'none' })} /> : null}
        </View>
        <Field label="이름" value={data?.name ?? ''} editable={false} />
        <Field label="소개 (선택)" value={intro} onChangeText={setIntro} error={errors.intro} placeholder="500자까지" maxLength={500} multiline onFocus={scroll.onFocus} />
        <View>
          <Section title="장르, 여러 개 가능" />
          <ChipGroup options={GENRE_OPTIONS} selected={genres} onPick={toggleGenre} />
        </View>
        <View>
          <PickRow label="지역" options={REGION_OPTIONS} selected={[region]} onPick={setRegion} />
          <SwitchRow label="새 부원 모집하기" sub="동아리 찾기에 모집 중으로 보여요" value={recruiting} onChange={setRecruiting} />
        </View>
        <Note>이름, 학교, 구분은 바꿀 수 없어요.</Note>
        <ErrorText>{errors.form}</ErrorText>
      </ScrollView>
    </ManageScreen>
  );
}
