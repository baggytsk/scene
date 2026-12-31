import { router } from 'expo-router';
import { useState, type ReactNode } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../api/errors';
import { isWeb } from '../../auth/tokens';
import { useCreateClub, type School } from '../../club/api';
import { askAfterAction } from '../../notification/push';
import { GENRE_OPTIONS, REGION_OPTIONS, type Genre, type Region } from '../../club/codes';
import { useNameNotice } from '../../club/NameNotice';
import { SchoolPicker } from '../../club/SchoolPicker';
import { pickPhoto, uploadPhoto, type PickedPhoto } from '../../photo';
import { CoverField } from '../../CoverField';
import { Finished } from '../../ui/blocks';
import { Button, ChipGroup, ErrorText, Field, Header, InfoRow, Label, Note, Screen, SwitchRow } from '../../ui/kit';
import { useFormScroll } from '../../ui/keyboard';
import { space } from '../../ui/tokens';

const TYPES = [
  { value: 'CLUB', label: '동아리' },
  { value: 'CREW', label: '크루' },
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
  // 모집은 꺼진 상태로 만든다. 준비되면 관리에서 켠다
  const [recruiting, setRecruiting] = useState(false);
  const [photo, setPhoto] = useState<PickedPhoto | null>(null);
  const [picking, setPicking] = useState(false);
  const [errors, setErrors] = useState<Errors>({});
  const [busy, setBusy] = useState(false);
  const [made, setMade] = useState<{ clubId: string; name: string }>();
  const scroll = useFormScroll();

  // 크루는 학교가 없다
  const schoolId = type === 'CREW' ? undefined : school?.schoolId;
  const { taken, notice } = useNameNotice(name, schoolId);
  const ready = name.trim().length >= 2 && !taken && !!region && (!isWeb || genres.length >= 1) && (type === 'CREW' || !!schoolId);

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
        schoolId,
        region: region!,
        genres,
        intro: intro || undefined,
        recruiting,
        coverPhotoId,
      });
      setMade(club);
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

  // 웹은 1개부터 3개까지. 올장르는 동아리 장르에 없어 고를 수 없다 (서버도 막는다)
  const toggleGenre = (g: Genre) => setGenres((list) => (list.includes(g) ? list.filter((x) => x !== g) : isWeb && list.length >= 3 ? list : [...list, g]));

  if (made) {
    return (
      <Screen>
        <Finished
          icon="check"
          title={`${made.name}\n동아리를 만들었어요`}
          action={
            <>
              <Button label="동아리 홈으로" onPress={() => router.dismissTo(`/club?clubId=${made.clubId}`)} />
              <Button
                variant="plain"
                label={recruiting ? '가입 질문 설정하기' : '모집 설정하기'}
                onPress={() => {
                  router.dismissTo(`/club?clubId=${made.clubId}`);
                  router.push(`/clubs/${made.clubId}/manage/${recruiting ? 'questions' : 'recruiting'}`);
                }}
              />
            </>
          }
        >
          {recruiting ? '이제 가입 신청을 받을 수 있어요.' : '가입 신청을 받으려면 모집을 켜 주세요.'}
        </Finished>
      </Screen>
    );
  }

  return (
    <Screen wide footer={<Button label="동아리 만들기" onPress={submit} busy={busy} disabled={!ready} />}>
      <Header title="동아리 만들기" />
      <ScrollView {...scroll.scrollProps} contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }} keyboardShouldPersistTaps="handled">
        <Field label="동아리 이름" value={name} onChangeText={setName} error={errors.name} placeholder="2~30자" maxLength={30} onFocus={scroll.onFocus} />
        {notice}
        <Choice label="구분">
          <ChipGroup options={TYPES} selected={[type]} onPick={setType} />
        </Choice>
        {type === 'CREW' ? null : (
          <View>
            <InfoRow label="학교" value={school?.name ?? '고르기'} onPress={() => setPicking(true)} />
            <Note>학교는 나중에 바꿀 수 없어요. 학교 동아리가 아니면 크루를 골라 주세요.</Note>
            <ErrorText>{errors.schoolId}</ErrorText>
          </View>
        )}
        <Choice label="지역">
          <ChipGroup options={REGION_OPTIONS} selected={region ? [region] : []} onPick={setRegion} />
        </Choice>
        <Choice label={isWeb ? '장르 (1개부터 3개까지)' : '장르 (여러 개 선택)'}>
          <ChipGroup options={GENRE_OPTIONS} selected={genres} onPick={toggleGenre} />
        </Choice>
        <SwitchRow label="모집 중으로 보여주기" sub="켜면 동아리 찾기에 모집 중으로 보여요" value={recruiting} onChange={setRecruiting} />
        <Field label="소개 (선택)" value={intro} onChangeText={setIntro} error={errors.intro} placeholder="500자까지" maxLength={500} multiline onFocus={scroll.onFocus} />
        <CoverField uri={photo?.uri} onPress={choosePhoto} />
        <Note>만든 사람이 소유자가 돼요. 가입은 승인을 거치고, 관리에서 바꿀 수 있어요. 가입 질문은 만든 뒤 가입 질문 설정에서 정해요.</Note>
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

/** 이름 아래에 칩을 모두 펼친 고르기 */
function Choice({ label, children }: { label: string; children: ReactNode }) {
  return (
    <View style={{ gap: space.sm }}>
      <Label>{label}</Label>
      {children}
    </View>
  );
}
