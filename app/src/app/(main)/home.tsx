import { router } from 'expo-router';
import { useState } from 'react';
import { Image, View } from 'react-native';
import { useMe, useRefreshMe } from '../../auth/session';
import { logout } from '../../auth/tokens';
import { Button, Loading, Screen, Sub, Title } from '../../ui/kit';

const STATUS: Record<string, string> = {
  WITHDRAWAL_PENDING: '탈퇴 대기 중인 계정이에요',
  SUSPENDED: '이용이 정지된 계정이에요',
};

/** 홈 자리 (S-10 본문은 뒤 묶음). 지금은 로그인 확인 · 로그아웃 */
export default function Home() {
  const me = useMe();
  const refreshMe = useRefreshMe();
  const [busy, setBusy] = useState(false);

  if (me.isPending) {
    return <Loading />;
  }
  if (!me.data) {
    return (
      <Screen>
        <Title>SCENE</Title>
        <Sub>로그인 없이 둘러보는 중이에요</Sub>
        <View style={{ flex: 1 }} />
        <Button label="로그인" onPress={() => router.replace('/login')} />
      </Screen>
    );
  }

  const signOut = async () => {
    setBusy(true);
    await logout();
    await refreshMe();
    setBusy(false);
    router.replace('/login');
  };

  const photo = me.data.profilePhoto;
  return (
    <Screen>
      <Title>SCENE</Title>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: 12 }}>
        {photo ? <Image source={{ uri: photo.thumbUrl }} style={{ width: 48, height: 48, borderRadius: 24 }} /> : null}
        <View>
          <Sub>{me.data.nickname}님, 반가워요</Sub>
          {STATUS[me.data.status] ? <Sub>{STATUS[me.data.status]}</Sub> : null}
        </View>
      </View>
      <View style={{ flex: 1 }} />
      <Button variant="plain" label="로그아웃" onPress={signOut} busy={busy} />
    </Screen>
  );
}
