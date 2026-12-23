import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView } from 'react-native';
import { ApiError, messageOf } from '../../../api/errors';
import { useMe, useRefreshMe } from '../../../auth/session';
import { useApply, useClub } from '../../../club/api';
import { askAfterAction } from '../../../notification/push';
import { REGIONS } from '../../../club/codes';
import { Button, ErrorText, Field, Header, Loading, Row, Screen, Text, notify } from '../../../ui/kit';
import { useFormScroll } from '../../../ui/keyboard';
import { color, space, type } from '../../../ui/tokens';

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
  const scroll = useFormScroll();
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

  const auto = club.data?.joinPolicy === 'AUTO';
  return (
    <Screen footer={<Button label="가입 신청하기" onPress={submit} busy={apply.isPending} disabled={needsRealName && realName.trim().length === 0} />}>
      <Header title="가입 신청" />
      <ScrollView {...scroll.scrollProps} contentContainerStyle={{ gap: space.lg, paddingBottom: space.lg }} keyboardShouldPersistTaps="handled">
        {club.data ? <Row title={club.data.name} sub={`${club.data.school?.name ?? REGIONS[club.data.region]}, ${club.data.recruiting ? '모집 중' : '모집 마감'}`} /> : null}
        {needsRealName ? (
          <Field
            label="실명"
            value={realName}
            onChangeText={setRealName}
            error={errors.realName}
            hint="동아리 운영진과 내가 신청한 행사의 주최자에게만 보여요. 회원 정보에 저장돼요."
            autoComplete="name"
            onFocus={scroll.onFocus}
          />
        ) : null}
        <Field
          label="동아리 닉네임 (선택)"
          value={nickname}
          onChangeText={setNickname}
          error={errors.nickname}
          maxLength={12}
          placeholder="비우면 내 닉네임을 써요"
          onFocus={scroll.onFocus}
        />
        <Field label="한 줄 소개 (선택)" value={bio} onChangeText={setBio} error={errors.bio} placeholder="30자까지" maxLength={30} onFocus={scroll.onFocus} />
        <Text style={[type.rowSub, { color: color.sub }]}>{auto ? '신청하면 바로 활동할 수 있어요.' : '승인 후 활동할 수 있어요. 30일 안에 처리되지 않으면 저절로 취소돼요.'}</Text>
        <ErrorText>{errors.form}</ErrorText>
      </ScrollView>
    </Screen>
  );
}
