import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Redirect, router } from 'expo-router';
import { useRef, useState } from 'react';
import { ScrollView, View } from 'react-native';
import { api } from '../../api/client';
import { ApiError, messageOf } from '../../api/errors';
import { useNicknameCheck } from '../../auth/nicknameCheck';
import { ME_KEY, useMe, type Me } from '../../auth/session';
import { unwrap, useMyClubs } from '../../club/api';
import { GENRE_OPTIONS, type Genre } from '../../club/codes';
import { roleOf } from '../../club/members';
import { PhotoCircle } from '../../PhotoCircle';
import { pickPhoto, uploadPhoto, type PickedPhoto } from '../../photo';
import { monthDay, seoulDate, todaySeoul } from '../../reservation/seoul';
import { ChipGroup, ErrorText, Field, Header, HeaderAction, Loading, Note, PickRow, Row, RowNote, Screen, Section, confirm } from '../../ui/kit';
import { useFormScroll } from '../../ui/keyboard';
import { useConfirmLeave } from '../../ui/leave';
import { space } from '../../ui/tokens';

/** S-51 프로필 수정. 동아리 안에서 따로 쓰는 프로필은 아래 줄에서 */
export default function EditProfile() {
  const me = useMe();
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  return <Form me={me.data} />;
}

const MAJORS = [
  { value: 'yes', label: '전공' },
  { value: 'no', label: '비전공' },
  { value: 'none', label: '안 적음' },
] as const;
const NO_YEAR = 0;
const FIRST_YEAR = 1980;

type Errors = Partial<Record<'nickname' | 'bio' | 'realName' | 'form', string>>;

function Form({ me }: { me: Me }) {
  const client = useQueryClient();
  const clubs = useMyClubs(true).data?.items?.filter((c) => c.status === 'ACTIVE') ?? [];
  const [nickname, setNickname] = useState(me.nickname);
  const [bio, setBio] = useState(me.bio ?? '');
  const [realName, setRealName] = useState(me.realName ?? '');
  /** 없으면 그대로, null이면 뺌 */
  const [photo, setPhoto] = useState<PickedPhoto | null>();
  /** 올렸는데 저장이 실패하면 다시 누를 때 또 올리지 않는다 */
  const uploaded = useRef<{ uri: string; photoId: string }>(undefined);
  const [major, setMajor] = useState(me.position.danceMajor);
  const [year, setYear] = useState(me.position.joinedYear);
  const [genres, setGenres] = useState<Genre[]>(me.position.genres);
  const [errors, setErrors] = useState<Errors>({});
  const check = useNicknameCheck(nickname, me.nickname);
  const scroll = useFormScroll();

  const nameChanged = realName.trim() !== (me.realName ?? '');
  const positionChanged = major !== me.position.danceMajor || year !== me.position.joinedYear || genres.join() !== me.position.genres.join();
  const changed = positionChanged || nickname.trim() !== me.nickname || bio.trim() !== (me.bio ?? '') || nameChanged || photo !== undefined;
  const leave = useConfirmLeave(changed);
  const thisYear = Number(todaySeoul().slice(0, 4));
  const years = [{ value: NO_YEAR, label: '안 적음' }, ...Array.from({ length: thisYear - FIRST_YEAR + 1 }, (_, i) => ({ value: thisYear - i, label: `${thisYear - i}년` }))];
  const lockedUntil = me.nicknameChangeableAt;

  const save = useMutation({
    mutationFn: async () => {
      if (photo && uploaded.current?.uri !== photo.uri) {
        uploaded.current = { uri: photo.uri, photoId: await uploadPhoto(photo, 'USER_PROFILE') };
      }
      // photoId를 비우면 서버가 사진을 뺀다 → 그대로 둘 때도 지금 사진을 보낸다
      const photoId = photo ? uploaded.current?.photoId : photo === null ? undefined : me.profilePhoto?.photoId;
      await unwrap(api.PUT('/me/profile', { body: { nickname: nickname.trim(), bio: bio.trim() || undefined, photoId } }));
      if (positionChanged) {
        await unwrap(api.PUT('/me/position', { body: { danceMajor: major, joinedYear: year, genres } }));
      }
      if (nameChanged) {
        await unwrap(api.PUT('/me/real-name', { body: { realName: realName.trim() } }));
      }
    },
    // 실명만 실패했으면 나머지는 이미 바뀌었다
    onSettled: () => Promise.all([client.invalidateQueries({ queryKey: ME_KEY }), client.invalidateQueries({ queryKey: ['club'] })]),
  });

  const submit = async () => {
    setErrors({});
    if (nameChanged && !realName.trim()) {
      setErrors({ realName: '실명은 지울 수 없어요' });
      return;
    }
    if (nameChanged && me.realName && !(await confirm('실명을 고칠까요?', '실명은 한 번만 고칠 수 있어요.', '고치기', 'primary'))) {
      return;
    }
    try {
      await save.mutateAsync();
      leave(() => router.back());
    } catch (e) {
      if (e instanceof ApiError && (e.code === 'NICKNAME_TAKEN' || e.code === 'NICKNAME_CHANGE_TOO_SOON')) {
        setErrors({ nickname: e.message });
      } else if (e instanceof ApiError && e.code === 'REAL_NAME_LOCKED') {
        setErrors({ realName: e.message });
      } else if (e instanceof ApiError && e.code === 'VALIDATION_FAILED' && e.problem.errors?.length) {
        setErrors({ nickname: e.fieldError('nickname'), bio: e.fieldError('bio'), realName: e.fieldError('realName') });
      } else {
        setErrors({ form: messageOf(e) });
      }
    }
  };

  const choosePhoto = async () => {
    try {
      const picked = await pickPhoto();
      if (picked) setPhoto(picked);
    } catch {
      setErrors({ form: '사진을 불러오지 못했어요.' });
    }
  };

  const uri = photo === undefined ? me.profilePhoto?.thumbUrl : photo?.uri;
  return (
    <Screen>
      <Header title="프로필 수정" right={<HeaderAction label="저장" onPress={submit} busy={save.isPending} disabled={!changed || nickname.trim().length < 2} />} />
      <ScrollView {...scroll.scrollProps} keyboardShouldPersistTaps="handled" contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <PhotoCircle
          uri={uri}
          name={nickname}
          label={uri ? '사진 변경' : '사진 추가'}
          onPress={choosePhoto}
          onRemove={uri ? () => setPhoto(me.profilePhoto ? null : undefined) : undefined}
        />
        <ErrorText>{errors.form}</ErrorText>
        <Field
          label="닉네임"
          value={nickname}
          onChangeText={(v) => {
            setNickname(v);
            setErrors((e) => ({ ...e, nickname: undefined }));
          }}
          error={errors.nickname ?? check.error}
          hint={lockedUntil ? `${monthDay(seoulDate(lockedUntil))}부터 바꿀 수 있어요` : check.hint}
          editable={!lockedUntil}
          maxLength={12}
          autoCapitalize="none"
          autoCorrect={false}
          onFocus={scroll.onFocus}
        />
        <Field label="한 줄 소개" value={bio} onChangeText={setBio} error={errors.bio} placeholder="30자까지" maxLength={30} onFocus={scroll.onFocus} />
        <Field
          label="실명"
          value={realName}
          onChangeText={setRealName}
          error={errors.realName}
          hint={`동아리 운영진과 내가 신청한 행사의 주최자에게만 보여요.${me.realNameEditable ? ' 한 번만 고칠 수 있어요.' : ''}`}
          editable={me.realNameEditable}
          autoComplete="name"
          onFocus={scroll.onFocus}
        />
        <View>
          <Section title="내 포지션" />
          <ChipGroup options={GENRE_OPTIONS} selected={genres} onPick={(g) => setGenres((list) => (list.includes(g) ? list.filter((x) => x !== g) : [...list, g]))} />
          <View style={{ paddingTop: space.sm, paddingBottom: space.md }}>
            <Note>주 장르예요. 같은 동아리 부원에게 보여요. 먼저 고른 둘이 부원 목록에 나와요.</Note>
          </View>
          <PickRow label="춤 전공" options={MAJORS} selected={[major === undefined ? 'none' : major ? 'yes' : 'no']} onPick={(v) => setMajor(v === 'none' ? undefined : v === 'yes')} />
          <Note>고등학교나 대학에서 춤, 무용을 전공했거나 전공하고 있으면 전공이에요. 나만 볼 수 있어요.</Note>
          <PickRow label="동아리 입부 연도" options={years} selected={[year ?? NO_YEAR]} onPick={(v) => setYear(v || undefined)} />
          <Note>춤 동아리나 크루에 처음 들어간 해예요. 고등학교 동아리도 포함하고, 학원과 레슨은 빼요. 여러 곳이면 가장 이른 해를 골라 주세요. 나만 볼 수 있어요.</Note>
        </View>
        {clubs.length ? (
          <View>
            <Section title="동아리 프로필" />
            {clubs.map((c) => (
              <Row key={c.clubId} title={c.name} sub={roleOf(c)} right={<RowNote>수정</RowNote>} onPress={() => router.push(`/clubs/${c.clubId}/me`)} />
            ))}
          </View>
        ) : null}
      </ScrollView>
    </Screen>
  );
}
