import { router } from 'expo-router';
import { useState } from 'react';
import { Image, Pressable, ScrollView, Text, View } from 'react-native';
import { ApiError, messageOf } from '../../api/errors';
import { useCreateClub, type School } from '../../club/api';
import { askAfterAction } from '../../notification/push';
import { CLUB_TYPES, GENRES, REGIONS, genreCodes, regionCodes, type ClubType, type Genre, type Region } from '../../club/codes';
import { SchoolPicker } from '../../club/SchoolPicker';
import { pickPhoto, uploadPhoto, type PickedPhoto } from '../../photo';
import { Button, Check, Chip, ErrorText, Field, Header, Screen, Sub, colors } from '../../ui/kit';

type Errors = Partial<Record<'name' | 'schoolId' | 'intro' | 'form', string>>;

/** S-32 동아리 만들기. 만든 사람이 소유자가 된다 */
export default function NewClub() {
  const create = useCreateClub();
  const [type, setType] = useState<ClubType>('CLUB');
  const [name, setName] = useState('');
  const [school, setSchool] = useState<School | undefined>();
  const [region, setRegion] = useState<Region | undefined>();
  const [genres, setGenres] = useState<Genre[]>([]);
  const [intro, setIntro] = useState('');
  const [recruiting, setRecruiting] = useState(true);
  const [photo, setPhoto] = useState<PickedPhoto | null>(null);
  const [picking, setPicking] = useState(false);
  const [errors, setErrors] = useState<Errors>({});
  const [busy, setBusy] = useState(false);

  const ready = name.trim().length >= 2 && !!region && (type === 'CREW' || !!school);

  const choosePhoto = async () => {
    try {
      const picked = await pickPhoto();
      if (picked) setPhoto(picked);
    } catch {
      setErrors({ form: '사진을 불러오지 못했어요.' });
    }
  };

  const submit = async () => {
    setBusy(true);
    setErrors({});
    try {
      const coverPhotoId = photo ? await uploadPhoto(photo, 'CLUB_COVER') : undefined;
      const club = await create.mutateAsync({
        type,
        name,
        schoolId: type === 'CLUB' ? school?.schoolId : undefined,
        region: region!,
        genres,
        intro: intro || undefined,
        recruiting,
        coverPhotoId,
      });
      router.replace(`/club?clubId=${club.clubId}`);
      void askAfterAction();
    } catch (e) {
      if (e instanceof ApiError && e.code === 'CLUB_NAME_TAKEN') {
        setErrors({ name: e.message });
      } else if (e instanceof ApiError && e.code === 'VALIDATION_FAILED' && e.problem.errors?.length) {
        setErrors({ name: e.fieldError('name'), schoolId: e.fieldError('schoolId'), intro: e.fieldError('intro') });
      } else {
        setErrors({ form: messageOf(e) });
      }
    } finally {
      setBusy(false);
    }
  };

  const toggleGenre = (g: Genre) => setGenres((list) => (list.includes(g) ? list.filter((x) => x !== g) : [...list, g]));

  return (
    <Screen>
      <Header title="동아리 만들기" />
      <ScrollView contentContainerStyle={{ gap: 16, paddingBottom: 24 }} keyboardShouldPersistTaps="handled">
        <Pressable accessibilityRole="button" accessibilityLabel="대표 사진" onPress={choosePhoto}>
          {photo ? (
            <Image source={{ uri: photo.uri }} style={{ width: '100%', aspectRatio: 16 / 9, borderRadius: 10 }} />
          ) : (
            <View style={{ aspectRatio: 16 / 9, borderRadius: 10, borderWidth: 1, borderColor: colors.line, alignItems: 'center', justifyContent: 'center' }}>
              <Text style={{ color: colors.sub }}>+ 대표 사진 (선택)</Text>
            </View>
          )}
        </Pressable>
        <View style={{ gap: 6 }}>
          <Sub>구분</Sub>
          <View style={{ flexDirection: 'row', gap: 8 }}>
            {(Object.keys(CLUB_TYPES) as ClubType[]).map((t) => (
              <Chip key={t} label={CLUB_TYPES[t]} on={type === t} onPress={() => setType(t)} />
            ))}
          </View>
          {type === 'CREW' ? <Sub>크루는 학교를 묻지 않아요</Sub> : null}
        </View>
        <Field label="이름 (필수 · 2~30자)" value={name} onChangeText={setName} error={errors.name} maxLength={30} hint="같은 학교에 같은 이름이 있으면 만들 수 없어요" />
        {type === 'CLUB' ? (
          <View style={{ gap: 6 }}>
            <Sub>학교 (필수)</Sub>
            <Chip label={school ? school.name : '학교 고르기 ▾'} on={!!school} onPress={() => setPicking(true)} />
            <ErrorText>{errors.schoolId}</ErrorText>
          </View>
        ) : null}
        <View style={{ gap: 6 }}>
          <Sub>지역 (필수)</Sub>
          <View style={{ flexDirection: 'row', gap: 6, flexWrap: 'wrap' }}>
            {regionCodes.map((code) => (
              <Chip key={code} label={REGIONS[code]} on={region === code} onPress={() => setRegion(code)} />
            ))}
          </View>
        </View>
        <View style={{ gap: 6 }}>
          <Sub>장르 (선택)</Sub>
          <View style={{ flexDirection: 'row', gap: 6, flexWrap: 'wrap' }}>
            {genreCodes.map((g) => (
              <Chip key={g} label={GENRES[g]} on={genres.includes(g)} onPress={() => toggleGenre(g)} />
            ))}
          </View>
        </View>
        <Field label="소개 (선택 · 500자)" value={intro} onChangeText={setIntro} error={errors.intro} maxLength={500} multiline style={{ minHeight: 96, borderWidth: 1, borderColor: colors.line, borderRadius: 8, padding: 12, fontSize: 16, textAlignVertical: 'top' }} />
        <Check label="모집 중으로 열기" checked={recruiting} onToggle={() => setRecruiting((v) => !v)} />
        <Sub>역할 운영진 · 멤버 · 뷰어가 생기고, 가입은 승인 후 '멤버'로 들어와요. 나중에 관리에서 바꿀 수 있어요</Sub>
        <ErrorText>{errors.form}</ErrorText>
        <Button label="만들기 — 내가 소유자가 됩니다" onPress={submit} busy={busy} disabled={!ready} />
      </ScrollView>
      <SchoolPicker
        visible={picking}
        onClose={() => setPicking(false)}
        onPick={(s) => {
          setSchool(s);
          setRegion(s.region);
          setPicking(false);
        }}
      />
    </Screen>
  );
}
