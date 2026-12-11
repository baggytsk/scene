import { router } from 'expo-router';
import { useEffect, useState } from 'react';
import { Image, Pressable, ScrollView, Text, View } from 'react-native';
import { ApiError, messageOf } from '../../../../api/errors';
import { useUpdateClubProfile } from '../../../../club/api';
import { GENRES, REGIONS, genreCodes, regionCodes, type Genre, type Region } from '../../../../club/codes';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { pickPhoto, uploadPhoto, type PickedPhoto } from '../../../../photo';
import { Button, Check, Chip, ErrorText, Field, Sub, colors } from '../../../../ui/kit';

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
    <ManageScreen title="동아리 정보 수정" club={club} need="CLUB_MANAGE">
      <ScrollView contentContainerStyle={{ gap: 16, paddingBottom: 24 }} keyboardShouldPersistTaps="handled">
        <Sub>
          {data?.name} · 이름 · 학교 · 구분은 바꿀 수 없어요
        </Sub>
        <Pressable accessibilityRole="button" accessibilityLabel="대표 사진" onPress={choosePhoto}>
          {shown ? (
            <Image source={{ uri: shown }} style={{ width: '100%', aspectRatio: 16 / 9, borderRadius: 10 }} />
          ) : (
            <View style={{ aspectRatio: 16 / 9, borderRadius: 10, borderWidth: 1, borderColor: colors.line, alignItems: 'center', justifyContent: 'center' }}>
              <Text style={{ color: colors.sub }}>+ 대표 사진 (선택)</Text>
            </View>
          )}
        </Pressable>
        {shown ? <Button variant="plain" label="사진 빼기" onPress={() => setCover({ kind: 'none' })} /> : null}
        <Field label="소개 (선택 · 500자)" value={intro} onChangeText={setIntro} error={errors.intro} maxLength={500} multiline style={{ minHeight: 96, borderWidth: 1, borderColor: colors.line, borderRadius: 8, padding: 12, fontSize: 16, textAlignVertical: 'top' }} />
        <Check label="모집 중" checked={recruiting} onToggle={() => setRecruiting((v) => !v)} />
        <View style={{ gap: 6 }}>
          <Sub>지역</Sub>
          <View style={{ flexDirection: 'row', gap: 6, flexWrap: 'wrap' }}>
            {regionCodes.map((code) => (
              <Chip key={code} label={REGIONS[code]} on={region === code} onPress={() => setRegion(code)} />
            ))}
          </View>
        </View>
        <View style={{ gap: 6 }}>
          <Sub>장르</Sub>
          <View style={{ flexDirection: 'row', gap: 6, flexWrap: 'wrap' }}>
            {genreCodes.map((g) => (
              <Chip key={g} label={GENRES[g]} on={genres.includes(g)} onPress={() => toggleGenre(g)} />
            ))}
          </View>
        </View>
        <ErrorText>{errors.form}</ErrorText>
        <Button label="저장" onPress={submit} busy={busy} />
      </ScrollView>
    </ManageScreen>
  );
}
