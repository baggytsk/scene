import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Redirect, router } from 'expo-router';
import { useRef, useState } from 'react';
import { ScrollView, View } from 'react-native';
import { api } from '../../api/client';
import { ApiError, messageOf } from '../../api/errors';
import { useNicknameCheck } from '../../auth/nicknameCheck';
import { ME_KEY, useMe, type Me } from '../../auth/session';
import { unwrap, useMyClubs } from '../../club/api';
import { roleOf } from '../../club/members';
import { PhotoCircle } from '../../PhotoCircle';
import { pickPhoto, uploadPhoto, type PickedPhoto } from '../../photo';
import { positionLabel } from '../../position';
import { monthDay, seoulDate } from '../../reservation/seoul';
import { ErrorText, Field, Header, HeaderAction, Loading, Row, RowNote, Screen, Section, confirm } from '../../ui/kit';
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
  const [errors, setErrors] = useState<Errors>({});
  const check = useNicknameCheck(nickname, me.nickname);
  const scroll = useFormScroll();

  const nameChanged = realName.trim() !== (me.realName ?? '');
  const changed = nickname.trim() !== me.nickname || bio.trim() !== (me.bio ?? '') || nameChanged || photo !== undefined;
  const leave = useConfirmLeave(changed);
  const lockedUntil = me.nicknameChangeableAt;

  const save = useMutation({
    mutationFn: async () => {
      if (photo && uploaded.current?.uri !== photo.uri) {
        uploaded.current = { uri: photo.uri, photoId: await uploadPhoto(photo, 'USER_PROFILE') };
      }
      // photoId를 비우면 서버가 사진을 뺀다 → 그대로 둘 때도 지금 사진을 보낸다
      const photoId = photo ? uploaded.current?.photoId : photo === null ? undefined : me.profilePhoto?.photoId;
      await unwrap(api.PUT('/me/profile', { body: { nickname: nickname.trim(), bio: bio.trim() || undefined, photoId } }));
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
        {/* 앞 서버의 회원 정보에는 없다 */}
        {me.position ? (
          <View>
            <Section title="내 포지션" />
            <Row title={positionLabel(me.position) ?? '아직 적지 않았어요'} sub="전공 여부, 입부 연도, 장르" lines={2} right={<RowNote>수정</RowNote>} onPress={() => router.push('/me/position')} />
          </View>
        ) : null}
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
