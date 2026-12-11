import { router, useLocalSearchParams } from 'expo-router';
import { useEffect, useState } from 'react';
import { ApiError, messageOf } from '../../../api/errors';
import { useMe } from '../../../auth/session';
import { useClub, useUpdateMyClubProfile } from '../../../club/api';
import { Button, ErrorText, Field, Header, Loading, Screen, Sub } from '../../../ui/kit';

/** 내 동아리 프로필. 빈칸이면 내 전역 닉네임 · 소개가 쓰인다 (지금 값은 동아리 칸 그대로를 미리보기에서 받는다) */
export default function MyClubProfile() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const me = useMe();
  const club = useClub(clubId);
  const save = useUpdateMyClubProfile(clubId);
  const [nickname, setNickname] = useState('');
  const [bio, setBio] = useState('');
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

  const submit = async () => {
    setErrors({});
    try {
      await save.mutateAsync({ nickname: nickname.trim() || undefined, bio: bio.trim() || undefined });
      router.back();
    } catch (e) {
      if (e instanceof ApiError && e.code === 'VALIDATION_FAILED' && e.problem.errors?.length) {
        setErrors({ nickname: e.fieldError('nickname'), bio: e.fieldError('bio') });
      } else {
        setErrors({ form: messageOf(e) });
      }
    }
  };

  return (
    <Screen>
      <Header title={`${club.data?.name ?? ''} 프로필`} />
      <Sub>이 동아리 안에서만 보여요. 비우면 내 프로필 값이 쓰여요</Sub>
      <Field
        label="동아리 닉네임"
        value={nickname}
        onChangeText={setNickname}
        error={errors.nickname}
        maxLength={12}
        placeholder={me.data?.nickname}
        hint="예: 23기 남진"
      />
      <Field label="한 줄 소개 (30자)" value={bio} onChangeText={setBio} error={errors.bio} maxLength={30} placeholder={me.data?.bio} />
      <ErrorText>{errors.form}</ErrorText>
      <Button label="저장" onPress={submit} busy={save.isPending} />
    </Screen>
  );
}
