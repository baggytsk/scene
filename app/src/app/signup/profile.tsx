import { router } from 'expo-router';
import { useState } from 'react';
import { Alert, ScrollView, View } from 'react-native';
import { api } from '../../api/client';
import { ApiError, apiError, messageOf } from '../../api/errors';
import { useNicknameCheck } from '../../auth/nicknameCheck';
import { signupDraft } from '../../auth/signupDraft';
import { queryClient } from '../../queryClient';
import { takeReturn } from '../../auth/returnTo';
import { saveTokens } from '../../auth/tokens';
import { pickPhoto, uploadPhoto, type PickedPhoto } from '../../photo';
import { PhotoCircle } from '../../PhotoCircle';
import { Button, ErrorText, Field, Header, HeaderNote, Screen, Title } from '../../ui/kit';
import { useFormScroll } from '../../ui/keyboard';
import { space } from '../../ui/tokens';

type Errors = Partial<Record<'nickname' | 'realName' | 'bio' | 'form', string>>;

/** S-04 프로필 입력 (가입 2/3). 소셜 값으로 미리 채우지 않는다. 사진은 가입 직후 프로필에 붙인다 */
export default function Profile() {
  const [photo, setPhoto] = useState<PickedPhoto | null>(null);
  const [realName, setRealName] = useState('');
  const [withRealName, setWithRealName] = useState(false);
  const [nickname, setNickname] = useState('');
  const [bio, setBio] = useState('');
  const [errors, setErrors] = useState<Errors>({});
  const [busy, setBusy] = useState(false);

  const check = useNicknameCheck(nickname);
  const scroll = useFormScroll();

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
      const { data, error, response } = await api.POST('/auth/signup', {
        body: {
          signupToken: signupDraft.token() ?? undefined,
          agreements: signupDraft.agreements(),
          nickname,
          realName: realName || undefined,
          bio: bio || undefined,
          deadlineAlert: signupDraft.deadlineAlert(),
        },
      });
      if (!data) {
        handleError(apiError(error, response));
        return;
      }
      await saveTokens(data);
      signupDraft.clear();
      if (photo) {
        await attachPhoto(photo, nickname, bio);
      }
      void queryClient.resetQueries();
      // 누르던 동작이 있으면 그리로, 없으면 동아리 연결(S-05)
      router.replace((takeReturn(null) ?? '/signup/club') as '/home');
    } catch (e) {
      setErrors({ form: messageOf(e) });
    } finally {
      setBusy(false);
    }
  };

  const handleError = (error: ApiError) => {
    switch (error.code) {
      case 'NICKNAME_TAKEN':
        return setErrors({ nickname: error.message });
      case 'VALIDATION_FAILED':
        return setErrors({
          nickname: error.fieldError('nickname'),
          realName: error.fieldError('realName'),
          bio: error.fieldError('bio'),
          form: error.problem.errors?.length ? undefined : error.message,
        });
      case 'TERMS_NOT_AGREED':
        return router.replace('/signup/terms');
      case 'UNAUTHORIZED':
        return router.replace({ pathname: '/login', params: { error: 'SIGNUP_EXPIRED' } });
      case 'ALREADY_SIGNED_UP':
        return router.replace({ pathname: '/login', params: { error: 'ALREADY_SIGNED_UP' } });
      default:
        return setErrors({ form: error.message });
    }
  };

  return (
    <Screen footer={<Button label="다음" onPress={submit} busy={busy} disabled={nickname.trim().length < 2 || check.checking || !!(errors.nickname ?? check.error)} />}>
      <Header title="프로필 입력" right={<HeaderNote>2 / 3</HeaderNote>} />
      <ScrollView {...scroll.scrollProps} contentContainerStyle={{ gap: space.lg, paddingBottom: space.lg }} keyboardShouldPersistTaps="handled">
        <Title>어떻게 부를까요?</Title>
        <View style={{ paddingVertical: space.md }}>
          <PhotoCircle uri={photo?.uri} name={nickname} onPress={choosePhoto} />
        </View>
        <Field
          label="닉네임"
          value={nickname}
          onChangeText={(v) => {
            setNickname(v);
            setErrors((e) => ({ ...e, nickname: undefined }));
          }}
          error={errors.nickname ?? check.error}
          hint={check.hint}
          placeholder="2~12자"
          maxLength={12}
          autoCapitalize="none"
          autoCorrect={false}
          onFocus={scroll.onFocus}
        />
        <Field label="한 줄 소개 (선택)" value={bio} onChangeText={setBio} error={errors.bio} placeholder="30자까지" maxLength={30} onFocus={scroll.onFocus} />
        {withRealName ? (
          <View>
            <Field
              label="실명 (선택)"
              value={realName}
              onChangeText={setRealName}
              error={errors.realName}
              hint="동아리 운영진과 내가 신청한 행사의 주최자에게만 보여요. 한 번만 고칠 수 있어요."
              autoComplete="name"
              autoFocus
              onFocus={scroll.onFocus}
            />
            <Button
              variant="plain"
              label="실명 적지 않기"
              onPress={() => {
                setWithRealName(false);
                setRealName('');
                setErrors((e) => ({ ...e, realName: undefined }));
              }}
            />
          </View>
        ) : (
          <Button variant="plain" label="실명 추가하기" onPress={() => setWithRealName(true)} />
        )}
        <ErrorText>{errors.form}</ErrorText>
      </ScrollView>
    </Screen>
  );
}

/** 가입은 끝났으니 사진이 실패해도 홈으로 간다 (프로필 수정 화면이 생기면 다시 올릴 곳을 안내한다) */
async function attachPhoto(photo: PickedPhoto, nickname: string, bio: string) {
  try {
    const photoId = await uploadPhoto(photo, 'USER_PROFILE');
    const { response } = await api.PUT('/me/profile', { body: { nickname, bio: bio || undefined, photoId } });
    if (!response.ok) {
      throw new Error();
    }
  } catch {
    Alert.alert('가입했어요', '사진은 올리지 못했어요. 사진 없이 시작할게요.');
  }
}
