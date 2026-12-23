import { router } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { useMe } from '../../auth/session';
import { roleOf, useMyClubs } from '../../club/api';
import { useAppliedEvents } from '../../event/api';
import { Bell } from '../../notification/Bell';
import { useMyReservations } from '../../reservation/api';
import { STATUSES } from '../../reservation/codes';
import { dayLabel, seoulDate, soonLabel } from '../../reservation/seoul';
import { UpcomingList } from '../../reservation/UpcomingList';
import { Badge, Card, CardSub, IconButton, Loading, Row, Screen, Section, Text, Title, TopBar } from '../../ui/kit';
import { space, type } from '../../ui/tokens';

const MAX_ROWS = 3;

/** S-10 홈: 인사, 가장 가까운 예약, 다가오는 행사, 내 동아리, 남은 예약 */
export default function Home() {
  const me = useMe();
  const signedIn = me.data?.status === 'ACTIVE';
  const upcoming = useMyReservations(signedIn);
  const clubs = useMyClubs(signedIn).data?.items?.filter((c) => c.status === 'ACTIVE') ?? [];
  const events = useAppliedEvents(!!me.data).filter((a) => a.event.status === 'PUBLISHED');
  if (me.isPending) {
    return <Loading />;
  }
  const [next, ...rest] = upcoming.data?.items ?? [];
  return (
    <Screen>
      <TopBar
        brand
        title="SCENE."
        right={
          <>
            <IconButton icon="search" name="동아리 찾기" onPress={() => router.push('/clubs')} />
            {me.data ? <Bell /> : null}
          </>
        }
      />
      <ScrollView style={{ flex: 1 }} showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.sm }}>
        <View style={{ paddingBottom: space.md }}>
          <Title>{me.data ? `안녕하세요, ${me.data.nickname}님` : '둘러보는 중이에요'}</Title>
        </View>
        {next ? (
          <Card onPress={() => router.push(`/clubs/${next.club.clubId}/reservations/${next.reservation.reservationId}`)}>
            <View style={{ flexDirection: 'row', alignItems: 'flex-start', gap: space.md }}>
              <View style={{ flex: 1, gap: space.xs }}>
                <Text style={type.rowTitle}>{`${soonLabel(next.reservation.startsAt)} ${next.reservation.memo ?? '예약'}`}</Text>
                <CardSub>{`${next.club.name}, ${next.resourceName}`}</CardSub>
              </View>
              <Badge label={next.reservation.status === 'PENDING' ? STATUSES.PENDING : '예약됨'} />
            </View>
          </Card>
        ) : null}
        <View>
          <Section title="다가오는 행사" />
          {events.slice(0, MAX_ROWS).map((a) => (
            <Row key={a.applicationId} title={a.event.title} sub={`${dayLabel(seoulDate(a.event.startsAt))}, 신청완료`} onPress={() => router.push(`/events/${a.event.eventId}`)} />
          ))}
          {events.length > MAX_ROWS ? <Row title="모두 보기" onPress={() => router.push('/me/applications')} /> : null}
          {events.length ? null : <Row title="행사 둘러보기" sub="배틀, 공연, 워크숍" onPress={() => router.navigate('/events')} />}
        </View>
        <View>
          <Section title="내 동아리" />
          {clubs.map((c) => (
            <Row key={c.clubId} title={c.name} sub={roleOf(c)} onPress={() => router.navigate(`/club?clubId=${c.clubId}`)} />
          ))}
          {clubs.length ? null : <Row title="동아리 찾기" sub="학교, 지역으로 검색" onPress={() => router.push('/clubs')} />}
        </View>
        {rest.length ? (
          <View>
            <Section title="다가오는 예약" />
            <UpcomingList items={rest} showClub limit={MAX_ROWS} />
          </View>
        ) : null}
      </ScrollView>
    </Screen>
  );
}
