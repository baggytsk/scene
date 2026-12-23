import { router } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../api/errors';
import { useCreateClub, type School } from '../../club/api';
import { askAfterAction } from '../../notification/push';
import { CLUB_TYPES, GENRE_OPTIONS, REGION_OPTIONS, type ClubType, type Genre, type Region } from '../../club/codes';
import { SchoolPicker } from '../../club/SchoolPicker';
import { pickPhoto, uploadPhoto, type PickedPhoto } from '../../photo';
import { CoverField } from '../../CoverField';
import { Button, ErrorText, Field, Header, InfoRow, PickRow, Screen, SwitchRow, Text } from '../../ui/kit';
import { useFormScroll } from '../../ui/keyboard';
import { color, space, type as text } from '../../ui/tokens';

const TYPES = (Object.keys(CLUB_TYPES) as ClubType[]).map((value) => ({ value, label: CLUB_TYPES[value] }));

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
  const scroll = useFormScroll();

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
    <Screen footer={<Button label="동아리 만들기" onPress={submit} busy={busy} disabled={!ready} />}>
      <Header title="동아리 만들기" />
      <ScrollView {...scroll.scrollProps} contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }} keyboardShouldPersistTaps="handled">
        <Field label="이름" value={name} onChangeText={setName} error={errors.name} placeholder="2~30자" maxLength={30} onFocus={scroll.onFocus} />
        <View>
          <PickRow label="구분" options={TYPES} selected={[type]} onPick={setType} />
          {type === 'CLUB' ? <InfoRow label="학교" value={school?.name ?? '고르기'} onPress={() => setPicking(true)} /> : null}
          <ErrorText>{errors.schoolId}</ErrorText>
          <PickRow label="지역" options={REGION_OPTIONS} selected={region ? [region] : []} onPick={setRegion} />
          <PickRow label="장르" placeholder="선택" multiple options={GENRE_OPTIONS} selected={genres} onPick={toggleGenre} />
          <SwitchRow label="모집 중" sub="동아리 찾기에서 가입 신청을 받아요" value={recruiting} onChange={setRecruiting} />
        </View>
        <CoverField uri={photo?.uri} onPress={choosePhoto} />
        <Field label="소개 (선택)" value={intro} onChangeText={setIntro} error={errors.intro} placeholder="500자까지" maxLength={500} multiline onFocus={scroll.onFocus} />
        <Text style={[text.rowSub, { color: color.sub }]}>만든 사람이 소유자가 돼요. 가입은 승인을 거치고, 관리에서 바꿀 수 있어요.</Text>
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
