import { router } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { useMe } from '../../auth/session';
import { useUnreadCount } from '../../notification/api';
import { useMyReservations } from '../../reservation/api';
import { UpcomingList } from '../../reservation/UpcomingList';
import { Button, Loading, Screen, Sub, Title } from '../../ui/kit';

/** 홈 자리 (S-10 본문은 뒤 묶음) */
export default function Home() {
  const me = useMe();
  const unread = useUnreadCount();
  const upcoming = useMyReservations(me.data?.status === 'ACTIVE');
  if (me.isPending) {
    return <Loading />;
  }
  return (
    <Screen>
      <Title>SCENE</Title>
      <Sub>{me.data ? `${me.data.nickname}님, 반가워요` : '로그인 없이 둘러보는 중이에요'}</Sub>
      <ScrollView style={{ flex: 1 }} contentContainerStyle={{ gap: 8 }}>
        {me.data && upcoming.data ? (
          <>
            <Sub>다가오는 일정</Sub>
            <UpcomingList items={upcoming.data.items ?? []} showClub limit={3} />
          </>
        ) : null}
      </ScrollView>
      {me.data ? (
        <Button
          variant="plain"
          label={unread.data ? `알림 ${unread.data > 99 ? '99+' : unread.data}` : '알림'}
          onPress={() => router.push('/notifications')}
        />
      ) : null}
      <Button variant="plain" label="동아리 찾기" onPress={() => router.push('/clubs')} />
    </Screen>
  );
}
