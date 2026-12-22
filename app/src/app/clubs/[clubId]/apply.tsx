import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView } from 'react-native';
import { ApiError, messageOf } from '../../../api/errors';
import { useMe, useRefreshMe } from '../../../auth/session';
import { useApply, useClub } from '../../../club/api';
import { askAfterAction } from '../../../notification/push';
import { Button, ErrorText, Field, Header, Loading, Screen, Sub, notify } from '../../../ui/kit';

type Errors = Partial<Record<'realName' | 'nickname' | 'bio' | 'form', string>>;

/** S-33 가입 신청. 실명은 회원에 없을 때만 묻는다 (동아리 가입엔 실명이 필요) */
export default function Apply() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const me = useMe();
  const refreshMe = useRefreshMe();
  const club = useClub(clubId);
  const apply = useApply(clubId);
  const [realName, setRealName] = useState('');
  const [nickname, setNickname] = useState('');
  const [bio, setBio] = useState('');
  const [errors, setErrors] = useState<Errors>({});

  if (me.isPending || club.isPending) {
    return <Loading />;
  }
  const needsRealName = !me.data?.realName;

  const submit = async () => {
    setErrors({});
    try {
      const result = await apply.mutateAsync({
        realName: needsRealName ? realName : undefined,
        nickname: nickname || undefined,
        bio: bio || undefined,
      });
      if (needsRealName) {
        await refreshMe();
      }
      void askAfterAction();
      if (result.status === 'ACTIVE') {
        notify('가입됐어요', `${club.data?.name ?? '동아리'} 부원이 됐어요.`);
        router.dismissTo(`/club?clubId=${clubId}`);
      } else {
        router.back();
      }
    } catch (e) {
      if (e instanceof ApiError && e.code === 'VALIDATION_FAILED' && e.problem.errors?.length) {
        setErrors({ realName: e.fieldError('realName'), nickname: e.fieldError('nickname'), bio: e.fieldError('bio') });
      } else if (e instanceof ApiError && e.code === 'REAL_NAME_REQUIRED') {
        setErrors({ realName: e.message });
      } else {
        setErrors({ form: messageOf(e) });
      }
    }
  };

  return (
    <Screen footer={<Button label="가입 신청" onPress={submit} busy={apply.isPending} disabled={needsRealName && realName.trim().length === 0} />}>
      <Header title={`${club.data?.name ?? ''} 가입 신청`} />
      <ScrollView contentContainerStyle={{ gap: 16 }} keyboardShouldPersistTaps="handled">
        {needsRealName ? (
          <Field
            label="실명 (필수)"
            value={realName}
            onChangeText={setRealName}
            error={errors.realName}
            hint="동아리 운영진과 내가 신청한 행사의 주최자에게만 보입니다 · 회원 정보에 저장돼요"
            autoComplete="name"
          />
        ) : null}
        <Field
          label="동아리 닉네임 (선택)"
          value={nickname}
          onChangeText={setNickname}
          error={errors.nickname}
          maxLength={12}
          placeholder={me.data?.nickname}
          hint="비우면 내 닉네임이 쓰여요 · 예: 23기 남진"
        />
        <Field label="한 줄 소개 (선택 · 30자)" value={bio} onChangeText={setBio} error={errors.bio} maxLength={30} />
        <Sub>30일 안에 처리되지 않으면 신청이 자동으로 취소돼요</Sub>
        <ErrorText>{errors.form}</ErrorText>
      </ScrollView>
    </Screen>
  );
}
