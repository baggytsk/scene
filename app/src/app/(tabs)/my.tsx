import { router } from 'expo-router';
import { useState } from 'react';
import { Image, Switch, View } from 'react-native';
import { useMe } from '../../auth/session';
import { isWeb, logout } from '../../auth/tokens';
import { usePushSetting } from '../../notification/api';
import { enableOnDevice } from '../../notification/push';
import { queryClient } from '../../queryClient';
import { Button, ErrorText, Loading, Row, Screen, Sub, Text, Title } from '../../ui/kit';
import { radius } from '../../ui/tokens';
import { messageOf } from '../../api/errors';

const STATUS: Record<string, string> = {
  WITHDRAWAL_PENDING: '탈퇴 대기 중인 계정이에요',
  SUSPENDED: '이용이 정지된 계정이에요',
};

/** 마이 탭 (S-50): 내 정보 · 내가 신청한 · 연 행사 · 내 글 활동 · (서비스 관리자) 행사 검수 · 알림 · 로그아웃 */
export default function My() {
  const me = useMe();
  const [busy, setBusy] = useState(false);
  const pushSetting = usePushSetting();

  if (me.isPending) {
    return <Loading />;
  }
  if (!me.data) {
    return (
      <Screen>
        <Title>마이</Title>
        <Sub>로그인하면 내 정보가 보여요</Sub>
        <View style={{ flex: 1 }} />
        <Button label="로그인" onPress={() => router.push('/login')} />
      </Screen>
    );
  }

  const signOut = async () => {
    setBusy(true);
    await logout();
    // 화면을 먼저 옮긴 뒤 비운다: 떠 있는 탭이 토큰 없이 다시 읽지 않게
    router.replace('/login');
    queryClient.clear();
  };

  // 켤 때는 폰 권한부터 받는다 (거절하면 설정으로 안내하고 서버 값은 그대로)
  const togglePush = async (on: boolean) => {
    if (on && !(await enableOnDevice())) {
      return;
    }
    pushSetting.mutate(on);
  };

  const photo = me.data.profilePhoto;
  return (
    <Screen>
      <Title>마이</Title>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: 12 }}>
        {photo ? <Image source={{ uri: photo.thumbUrl }} style={{ width: 48, height: 48, borderRadius: radius.pill }} /> : null}
        <View>
          <Sub>{me.data.nickname}</Sub>
          {STATUS[me.data.status] ? <Sub>{STATUS[me.data.status]}</Sub> : null}
        </View>
      </View>
      <View>
        <Row title="내가 신청한 행사" onPress={() => router.push('/me/applications')} />
        <Row title="내가 연 행사" onPress={() => router.push('/me/events')} />
        <Row title="내 글 활동" onPress={() => router.push('/me/posts')} />
        {me.data.serviceAdmin ? <Row title="행사 검수" sub="서비스 관리자" onPress={() => router.push('/admin/reviews')} /> : null}
      </View>
      {isWeb ? null : (
        <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', paddingVertical: 8 }}>
          <Text>알림 받기</Text>
          <Switch value={pushSetting.isPending ? pushSetting.variables : me.data.pushEnabled} onValueChange={togglePush} />
        </View>
      )}
      {pushSetting.isError ? <ErrorText>{messageOf(pushSetting.error)}</ErrorText> : null}
      <View style={{ flex: 1 }} />
      <Button variant="plain" label="로그아웃" onPress={signOut} busy={busy} />
    </Screen>
  );
}
