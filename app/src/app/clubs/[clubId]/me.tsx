import { router, useLocalSearchParams } from 'expo-router';
import { useEffect, useRef, useState } from 'react';
import { Pressable, ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../api/errors';
import { useMe } from '../../../auth/session';
import { useClub, useUpdateMyClubProfile } from '../../../club/api';
import { pickPhoto, uploadPhoto, type PickedPhoto } from '../../../photo';
import { Avatar, Button, ErrorText, Field, Header, Loading, Screen, Sub, Text } from '../../../ui/kit';
import { useFormScroll } from '../../../ui/keyboard';
import { color, size, space, type } from '../../../ui/tokens';

/** 사진: 그대로 · 새로 고름 · 뺌 */
type Photo = { kind: 'keep' } | { kind: 'new'; photo: PickedPhoto } | { kind: 'none' };

/** 내 동아리 프로필. 빈칸이면 내 전역 닉네임 · 소개 · 사진이 쓰인다 (지금 값은 동아리 칸 그대로를 미리보기에서 받는다) */
export default function MyClubProfile() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const me = useMe();
  const club = useClub(clubId);
  const save = useUpdateMyClubProfile(clubId);
  const [nickname, setNickname] = useState('');
  const [bio, setBio] = useState('');
  const [photo, setPhoto] = useState<Photo>({ kind: 'keep' });
  /** 올렸는데 저장이 실패하면 다시 누를 때 또 올리지 않는다 */
  const uploaded = useRef<{ uri: string; photoId: string }>(undefined);
  const [busy, setBusy] = useState(false);
  const scroll = useFormScroll();
  const [loaded, setLoaded] = useState(false);
  const [errors, setErrors] = useState<{ nickname?: string; bio?: string; form?: string }>({});

  const my = club.data?.myMembership;
  useEffect(() => {
    if (my && !loaded) {
      setNickname(my.nickname ?? '');
      setBio(my.bio ?? '');
      setLoaded(true);
    }
  }, [my, loaded]);

  if (club.isPending || me.isPending) {
    return <Loading />;
  }

  const choosePhoto = async () => {
    try {
      const picked = await pickPhoto();
      if (picked) setPhoto({ kind: 'new', photo: picked });
    } catch {
      setErrors({ form: '사진을 불러오지 못했어요.' });
    }
  };

  const submit = async () => {
    setBusy(true);
    setErrors({});
    try {
      if (photo.kind === 'new' && uploaded.current?.uri !== photo.photo.uri) {
        uploaded.current = { uri: photo.photo.uri, photoId: await uploadPhoto(photo.photo, 'MEMBER_PROFILE', clubId) };
      }
      await save.mutateAsync({
        nickname: nickname.trim() || undefined,
        bio: bio.trim() || undefined,
        photoId: photo.kind === 'new' ? uploaded.current?.photoId : undefined,
        removePhoto: photo.kind === 'none' || undefined,
      });
      router.back();
    } catch (e) {
      if (e instanceof ApiError && e.code === 'VALIDATION_FAILED' && e.problem.errors?.length) {
        setErrors({ nickname: e.fieldError('nickname'), bio: e.fieldError('bio') });
      } else {
        setErrors({ form: messageOf(e) });
      }
    } finally {
      setBusy(false);
    }
  };

  const clubPhoto = photo.kind === 'new' ? photo.photo.uri : photo.kind === 'keep' ? my?.profilePhotoThumbUrl : undefined;

  return (
    <Screen
      footer={
        scroll.typing ? undefined : (
          <>
            <ErrorText>{errors.form}</ErrorText>
            <Button label="저장" onPress={submit} busy={busy} />
          </>
        )
      }
    >
      <Header title={`${club.data?.name ?? ''} 프로필`} />
      <ScrollView {...scroll.scrollProps} keyboardShouldPersistTaps="handled" contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <Sub>이 동아리에서만 보여요. 비우면 내 프로필을 써요</Sub>
        <View style={{ alignItems: 'center' }}>
          <Pressable accessibilityRole="button" accessibilityLabel="동아리 프로필 사진 바꾸기" onPress={choosePhoto} style={{ alignItems: 'center', gap: space.sm }}>
            <Avatar uri={clubPhoto ?? me.data?.profilePhoto?.thumbUrl} name={nickname.trim() || me.data?.nickname || ''} size={size.avatarLg} />
            <Text style={[type.label, { color: color.sub }]}>사진 바꾸기</Text>
          </Pressable>
          {clubPhoto ? <Button variant="plain" label="동아리 사진 빼기" onPress={() => setPhoto({ kind: 'none' })} /> : null}
        </View>
        <Field
          onFocus={scroll.onFocus}
          label="동아리 닉네임"
          value={nickname}
          onChangeText={setNickname}
          error={errors.nickname}
          maxLength={12}
          placeholder={me.data?.nickname}
          hint="예: 23기 남진"
        />
        <Field onFocus={scroll.onFocus} label="한 줄 소개 (30자)" value={bio} onChangeText={setBio} error={errors.bio} maxLength={30} placeholder={me.data?.bio} />
      </ScrollView>
    </Screen>
  );
}
