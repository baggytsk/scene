import { router } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { useMe } from '../../auth/session';
import { isWeb, logout } from '../../auth/tokens';
import { useMyClubs } from '../../club/api';
import { useAppliedEvents, useHostedEvents } from '../../event/api';
import { usePushSetting } from '../../notification/api';
import { enableOnDevice } from '../../notification/push';
import { queryClient } from '../../queryClient';
import { Avatar, Button, Card, CardSub, Empty, ErrorText, InfoRow, Loading, Screen, SwitchRow, Text, TopBar } from '../../ui/kit';
import { space, type } from '../../ui/tokens';
import { messageOf } from '../../api/errors';

const STATUS: Record<string, string> = {
  WITHDRAWAL_PENDING: '탈퇴 대기 중인 계정이에요',
  SUSPENDED: '이용이 정지된 계정이에요',
};

/** S-50 마이페이지. 행사 검수는 서비스 관리자만 */
export default function My() {
  const me = useMe();
  const [busy, setBusy] = useState(false);
  const pushSetting = usePushSetting();
  const clubs = useMyClubs(!!me.data).data?.items;
  const applied = useAppliedEvents(!!me.data).length;
  const hosted = useHostedEvents('UPCOMING', !!me.data).data?.items.length;

  if (me.isPending) {
    return <Loading />;
  }
  if (!me.data) {
    return (
      <Screen>
        <TopBar title="마이페이지" />
        <Empty title="로그인이 필요해요" action={<Button label="로그인" onPress={() => router.push('/login')} />}>
          로그인하면 내 정보가 보여요.
        </Empty>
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

  const active = clubs?.filter((c) => c.status === 'ACTIVE') ?? [];
  const pending = clubs?.filter((c) => c.status === 'PENDING').length ?? 0;
  return (
    <Screen>
      <TopBar title="마이페이지" />
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.md }}>
        <Card onPress={() => router.push('/me/profile')}>
          <View style={{ flexDirection: 'row', alignItems: 'center', gap: 14 }}>
            <Avatar uri={me.data.profilePhoto?.thumbUrl} name={me.data.nickname} size={44} />
            <View style={{ flex: 1, gap: 2 }}>
              <Text style={type.rowTitle}>{me.data.nickname}</Text>
              <CardSub>{STATUS[me.data.status] ?? ([active[0]?.name, me.data.bio].filter(Boolean).join(', ') || '프로필을 채워 보세요')}</CardSub>
            </View>
          </View>
        </Card>
        <View>
          <InfoRow label="내가 신청한 행사" badge={count(applied)} onPress={() => router.push('/me/applications')} />
          <InfoRow label="내가 연 행사" badge={count(hosted)} onPress={() => router.push('/me/events')} />
          <InfoRow label="가입 신청 현황" badge={count(pending)} onPress={() => router.push('/me/clubs')} />
          <InfoRow label="내 글 활동" onPress={() => router.push('/me/posts')} />
          {me.data.serviceAdmin ? <InfoRow label="행사 검수" onPress={() => router.push('/admin/reviews')} /> : null}
        </View>
        <View style={{ paddingTop: space.sm }}>
          {isWeb ? null : <SwitchRow label="알림 받기" value={pushSetting.isPending ? pushSetting.variables : me.data.pushEnabled} onChange={togglePush} />}
          <ErrorText>{pushSetting.isError ? messageOf(pushSetting.error) : undefined}</ErrorText>
          <InfoRow label="약관, 정책" onPress={() => router.push('/me/policies')} />
        </View>
        <Button variant="plain" label="로그아웃" onPress={signOut} busy={busy} />
      </ScrollView>
    </Screen>
  );
}

/** 0이면 배지 대신 › */
const count = (n: number | undefined) => (n ? String(n) : undefined);
