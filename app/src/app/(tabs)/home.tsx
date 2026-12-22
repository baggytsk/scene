import { router } from 'expo-router';
import { Pressable, ScrollView, View } from 'react-native';
import { useMe } from '../../auth/session';
import { useAppliedEvents } from '../../event/api';
import { useUnreadCount } from '../../notification/api';
import { useMyReservations } from '../../reservation/api';
import { STATUSES } from '../../reservation/codes';
import { label, rangeLabel } from '../../reservation/seoul';
import { UpcomingList } from '../../reservation/UpcomingList';
import { Badge, Card, CardSub, Icon, Loading, Row, Screen, Section, Sub, Text, Title } from '../../ui/kit';
import { color, radius, space, type } from '../../ui/tokens';

/** S-10 홈: 인사 · 가장 가까운 예약 카드 · 다가오는 일정 · 신청한 행사 · 동아리 찾기 */
export default function Home() {
  const me = useMe();
  const unread = useUnreadCount();
  const upcoming = useMyReservations(me.data?.status === 'ACTIVE');
  const events = useAppliedEvents(!!me.data).filter((a) => a.event.status === 'PUBLISHED');
  if (me.isPending) {
    return <Loading />;
  }
  const items = upcoming.data?.items ?? [];
  const [next, ...rest] = items;
  return (
    <Screen>
      <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', paddingTop: space.sm }}>
        <Text style={type.title}>SCENE.</Text>
        {me.data ? <Bell count={unread.data ?? 0} /> : null}
      </View>
      <ScrollView style={{ flex: 1 }} contentContainerStyle={{ gap: space.lg, paddingTop: space.lg }}>
        <Title>{me.data ? `안녕하세요, ${me.data.nickname}님` : '둘러보는 중이에요'}</Title>
        {next ? (
          <Card onPress={() => router.push(`/clubs/${next.club.clubId}/reservations/${next.reservation.reservationId}`)}>
            <View style={{ flexDirection: 'row', alignItems: 'flex-start', gap: space.md }}>
              <View style={{ flex: 1, gap: space.xs }}>
                <Text style={type.rowTitle}>{rangeLabel(next.reservation.startsAt, next.reservation.endsAt)}</Text>
                <CardSub>{`${next.club.name} · ${next.resourceName}${next.reservation.memo ? ` · ${next.reservation.memo}` : ''}`}</CardSub>
              </View>
              <Badge label={next.reservation.status === 'PENDING' ? STATUSES.PENDING : '예약됨'} />
            </View>
          </Card>
        ) : null}
        {me.data && upcoming.data ? (
          <View>
            <Section title="다가오는 일정" />
            {rest.length > 0 ? <UpcomingList items={rest} showClub limit={3} /> : next ? null : <Sub>다가오는 예약이 없어요</Sub>}
          </View>
        ) : null}
        {events.length ? (
          <View>
            <Section title="다가오는 행사" />
            {events.slice(0, 3).map((a) => (
              <Row key={a.applicationId} title={a.event.title} sub={`${label(a.event.startsAt)} · ${a.ticketName}`} onPress={() => router.push(`/events/${a.event.eventId}`)} />
            ))}
            {events.length > 3 ? <Row title="모두 보기" onPress={() => router.push('/me/applications')} /> : null}
          </View>
        ) : null}
        <View>
          <Section title="동아리" />
          <Row title="동아리 찾기" sub="이름으로 검색" onPress={() => router.push('/clubs')} />
        </View>
      </ScrollView>
    </Screen>
  );
}

/** 알림 종. 안 읽은 알림이 있으면 숫자 */
function Bell({ count }: { count: number }) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={count ? `알림 ${count}개 안 읽음` : '알림'}
      hitSlop={10}
      onPress={() => router.push('/notifications')}
      style={{ width: 44, height: 44, alignItems: 'center', justifyContent: 'center' }}
    >
      <Icon name="bell" />
      {count ? (
        <View
          style={{
            position: 'absolute',
            top: 4,
            right: 2,
            minWidth: 18,
            height: 18,
            paddingHorizontal: 4,
            borderRadius: radius.pill,
            backgroundColor: color.danger,
            alignItems: 'center',
            justifyContent: 'center',
          }}
        >
          <Text style={[type.micro, { color: color.onPrimary }]}>{count > 99 ? '99+' : String(count)}</Text>
        </View>
      ) : null}
    </Pressable>
  );
}
