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
import { ErrorState, ErrorText, Button, Field, Header, Loading, Note, Screen, Section } from '../../ui/kit';
import { ClubRow } from '../../club/ClubRow';
import { IconRow, RetryLine } from '../../ui/blocks';
import { useFormScroll } from '../../ui/keyboard';
import { useConfirmLeave } from '../../ui/leave';
import { space } from '../../ui/tokens';
import { ProfileShell, useWebWide } from '../../me/ProfileShell';
import { ClubProfileInline } from '../../me/ClubProfileInline';
import { isWeb } from '../../auth/tokens';

/** S-51 프로필 수정. 동아리 안에서 따로 쓰는 프로필은 아래 줄에서 */
export default function EditProfile() {
  const me = useMe();
  if (me.isPending) return <Loading />;
  if (!me.data) {
    // 회원 정보를 읽지 못한 것과 로그인하지 않은 것은 다르다
    if (me.isError) {
      return (
        <ProfileShell><Screen wide={isWeb}>
          <Header title="프로필 수정" />
          <ErrorState message={messageOf(me.error)} onRetry={() => void me.refetch()} />
        </Screen></ProfileShell>
      );
    }
    return <Redirect href="/login" />;
  }
  return <Form me={me.data} />;
}

type Errors = Partial<Record<'nickname' | 'bio' | 'form', string>>;

function Form({ me }: { me: Me }) {
  const client = useQueryClient();
  const myClubs = useMyClubs(true);
  const clubs = myClubs.data?.items?.filter((c) => c.status === 'ACTIVE') ?? [];
  const [nickname, setNickname] = useState(me.nickname);
  const [bio, setBio] = useState(me.bio ?? '');
  /** 없으면 그대로, null이면 뺌 */
  const [photo, setPhoto] = useState<PickedPhoto | null>();
  /** 올렸는데 저장이 실패하면 다시 누를 때 또 올리지 않는다 */
  const uploaded = useRef<{ uri: string; photoId: string }>(undefined);
  const [errors, setErrors] = useState<Errors>({});
  const check = useNicknameCheck(nickname, me.nickname);
  const scroll = useFormScroll();
  const wide = useWebWide();

  const changed = nickname.trim() !== me.nickname || bio.trim() !== (me.bio ?? '') || photo !== undefined;
  const leave = useConfirmLeave(changed);
  // 읽어 둔 회원 정보가 오래됐어도 바꿀 수 있는 때가 지났으면 잠그지 않는다 (서버도 지난 때부터 받는다)
  const lockedUntil = me.nicknameChangeableAt && Date.parse(me.nicknameChangeableAt) > Date.now() ? me.nicknameChangeableAt : undefined;
  // 앞 서버의 회원 정보에는 이 칸이 없다
  const realNameEditable: boolean | undefined = me.realNameEditable;

  const save = useMutation({
    mutationFn: async () => {
      if (photo && uploaded.current?.uri !== photo.uri) {
        uploaded.current = { uri: photo.uri, photoId: await uploadPhoto(photo, 'USER_PROFILE') };
      }
      // photoId를 비우면 서버가 사진을 뺀다 → 그대로 둘 때도 지금 사진을 보낸다
      const photoId = photo ? uploaded.current?.photoId : photo === null ? undefined : me.profilePhoto?.photoId;
      // 소개는 비운 값을 그대로 보낸다. 서버가 빈 소개를 없음으로 바꿔 지운다
      // 바꿀 수 없는 동안에는 닉네임을 보내지 않는다. 서버가 지금 닉네임을 그대로 둔다
      await unwrap(api.PUT('/me/profile', { body: { nickname: lockedUntil ? undefined : nickname.trim(), bio: bio.trim(), photoId } }));
    },
    onSettled: () => Promise.all([client.invalidateQueries({ queryKey: ME_KEY }), client.invalidateQueries({ queryKey: ['club'] })]),
  });

  const submit = async () => {
    setErrors({});
    try {
      await save.mutateAsync();
      leave(() => router.back());
    } catch (e) {
      if (e instanceof ApiError && (e.code === 'NICKNAME_TAKEN' || e.code === 'NICKNAME_CHANGE_TOO_SOON')) {
        setErrors({ nickname: e.message });
      } else if (e instanceof ApiError && e.code === 'VALIDATION_FAILED' && e.problem.errors?.length) {
        setErrors({ nickname: e.fieldError('nickname'), bio: e.fieldError('bio') });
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
    <ProfileShell><Screen wide={isWeb}
      footer={
        // 키보드가 떠 있어도 저장 버튼과 오류가 보여야 한다 (화면 틀이 키보드 위로 올린다)
        <>
          <ErrorText>{errors.form}</ErrorText>
          <Button label={isWeb ? '기본 프로필 저장하기' : '저장하기'} onPress={submit} busy={save.isPending} disabled={!changed || nickname.trim().length < 2 || !!check.error || !!check.checking} />
        </>
      }
    >
      <Header title="프로필 수정" />
      <ScrollView {...scroll.scrollProps} showsVerticalScrollIndicator={false} keyboardShouldPersistTaps="handled" contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <View style={wide ? { flexDirection: 'row', alignItems: 'flex-start', gap: space.xxl } : undefined}>
          <View style={wide ? { flex: 1.1, gap: space.lg } : { gap: space.lg }}>
        <PhotoCircle
          uri={uri}
          name={nickname}
          label={uri ? '사진 변경' : '사진 추가'}
          onPress={choosePhoto}
          onRemove={uri ? () => setPhoto(me.profilePhoto ? null : undefined) : undefined}
        />
        <View style={lockedUntil ? { opacity: 0.55 } : undefined}>
          <Field
            label="닉네임"
            value={nickname}
            onChangeText={(v) => {
              setNickname(v);
              setErrors((e) => ({ ...e, nickname: undefined }));
            }}
            error={errors.nickname ?? check.error ?? (nickname.trim().length === 1 ? '닉네임은 두 글자부터 쓸 수 있어요' : undefined)}
            hint={
              lockedUntil
                ? `${monthDay(seoulDate(lockedUntil))}부터 바꿀 수 있어요`
                : check.checking
                  ? '닉네임을 확인하고 있어요'
                  : (check.hint ?? '바꾸면 30일 동안 다시 바꿀 수 없어요')
            }
            editable={!lockedUntil}
            accessibilityState={{ disabled: !!lockedUntil }}
            maxLength={12}
            autoCapitalize="none"
            autoCorrect={false}
            onFocus={scroll.onFocus}
          />
        </View>
        <Field label="한 줄 소개" value={bio} onChangeText={setBio} error={errors.bio} placeholder="30자까지" maxLength={30} onFocus={scroll.onFocus} />
          </View>
          <View style={wide ? { flex: 1, gap: space.lg } : { gap: space.lg }}>
        <View>
          {/* 앞 서버의 회원 정보에는 없다 */}
          {me.position ? <IconRow icon="joined" title="내 포지션" value={positionLabel(me.position) ?? '적지 않음'} onPress={() => router.push('/me/position')} /> : null}
          <IconRow icon="my" title="실명" value={me.realName ?? (realNameEditable === undefined ? '지금 버전에서는 고칠 수 없어요' : '적지 않음')} onPress={() => router.push('/me/real-name')} />
        </View>
        {/* 불러오는 동안과 못 불러왔을 때도 묶음은 남긴다. 동아리가 없는 것으로 보이면 안 된다 */}
        {clubs.length || myClubs.isPending || myClubs.isError ? (
          isWeb && clubs.length ? (
            <ClubProfileInline clubs={clubs} me={me} />
          ) : (
            <View>
              <Section title="동아리 프로필" />
              {clubs.map((c) => (
                <ClubRow key={c.clubId} name={c.name} photo={c.coverThumbUrl} sub={[c.nickname && `닉네임 ${c.nickname}`, roleOf(c)].filter(Boolean).join(', ')} onPress={() => router.push(`/clubs/${c.clubId}/me`)} />
              ))}
              {myClubs.isPending && !clubs.length ? <Note>동아리 목록을 불러오고 있어요.</Note> : null}
              {myClubs.isError ? <RetryLine what="동아리 목록을" onRetry={() => void myClubs.refetch()} /> : null}
            </View>
          )
        ) : null}
          </View>
        </View>
      </ScrollView>
    </Screen></ProfileShell>
  );
}
