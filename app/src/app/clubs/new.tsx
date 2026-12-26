import { router } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../api/errors';
import { useCreateClub, type School } from '../../club/api';
import { askAfterAction } from '../../notification/push';
import { GENRE_OPTIONS, REGION_OPTIONS, type Genre, type Region } from '../../club/codes';
import { useNameNotice } from '../../club/NameNotice';
import { SchoolPicker } from '../../club/SchoolPicker';
import { pickPhoto, uploadPhoto, type PickedPhoto } from '../../photo';
import { CoverField } from '../../CoverField';
import { Button, ChipGroup, ErrorText, Field, Header, InfoRow, Note, PickRow, Screen, Section, SwitchRow } from '../../ui/kit';
import { useFormScroll } from '../../ui/keyboard';
import { space } from '../../ui/tokens';

const TYPES = [
  { value: 'CLUB', label: '동아리' },
  { value: 'CREW', label: '크루' },
  { value: 'SMALL', label: '소모임' },
] as const;

type Errors = Partial<Record<'name' | 'schoolId' | 'intro' | 'form', string>>;

/** S-32 동아리 만들기. 만든 사람이 소유자가 된다 */
export default function NewClub() {
  const create = useCreateClub();
  const [type, setType] = useState<(typeof TYPES)[number]['value']>('CLUB');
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
  const scroll = useFormScroll();

  // 크루는 학교가 없고, 소모임은 있어도 없어도 된다
  const schoolId = type === 'CREW' ? undefined : school?.schoolId;
  const { taken, notice } = useNameNotice(name, schoolId);
  const ready = name.trim().length >= 2 && !taken && !!region && (type !== 'CLUB' || !!schoolId);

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
        type: schoolId ? 'CLUB' : 'CREW',
        smallGroup: type === 'SMALL',
        name,
        schoolId,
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
    <Screen footer={<Button label="동아리 만들기" onPress={submit} busy={busy} disabled={!ready} />}>
      <Header title="동아리 만들기" />
      <ScrollView {...scroll.scrollProps} contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }} keyboardShouldPersistTaps="handled">
        <Field label="이름" value={name} onChangeText={setName} error={errors.name} placeholder="2~30자" maxLength={30} onFocus={scroll.onFocus} />
        {notice}
        <View>
          <PickRow label="구분" options={TYPES} selected={[type]} onPick={setType} />
          {type === 'CREW' ? null : (
            <>
              <InfoRow label={type === 'SMALL' ? '학교 (선택)' : '학교'} value={school?.name ?? '고르기'} onPress={() => setPicking(true)} />
              {type === 'SMALL' && school ? <Button variant="plain" label="학교 빼기" onPress={() => setSchool(undefined)} /> : null}
              <Note>학교는 나중에 바꿀 수 없어요.</Note>
            </>
          )}
          <ErrorText>{errors.schoolId}</ErrorText>
          <PickRow label="지역" options={REGION_OPTIONS} selected={region ? [region] : []} onPick={setRegion} />
          <SwitchRow label="새 부원 모집하기" sub="동아리 찾기에 모집 중으로 보여요" value={recruiting} onChange={setRecruiting} />
        </View>
        <View>
          <Section title="장르, 여러 개 가능" />
          <ChipGroup options={GENRE_OPTIONS} selected={genres} onPick={toggleGenre} />
        </View>
        <CoverField uri={photo?.uri} onPress={choosePhoto} />
        <Field label="소개 (선택)" value={intro} onChangeText={setIntro} error={errors.intro} placeholder="500자까지" maxLength={500} multiline onFocus={scroll.onFocus} />
        <Note>만든 사람이 소유자가 돼요. 가입은 승인을 거치고, 관리에서 바꿀 수 있어요.</Note>
        <ErrorText>{errors.form}</ErrorText>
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
