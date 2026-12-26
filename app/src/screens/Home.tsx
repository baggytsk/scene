import { router } from 'expo-router';
import { RefreshControl, ScrollView, View } from 'react-native';
import { useMe } from '../auth/session';
import { useClubSearch, useMyClubs } from '../club/api';
import { newPostsText, roleOf } from '../club/members';
import { useAppliedEvents, useEventWindow, useInvalidateEvents } from '../event/api';
import { ExploreRow } from '../event/ExploreRow';
import { NO_FILTER, withTab } from '../event/filter';
import { Bell } from '../notification/Bell';
import { useMyReservations } from '../reservation/api';
import { seoulDate, todaySeoul } from '../reservation/seoul';
import { useShortcut } from '../reservation/useShortcut';
import { TodayCard } from '../reservation/TodayCard';
import { UpcomingList } from '../reservation/UpcomingList';
import { ListLoading, More } from '../ui/blocks';
import { Avatar, Badge, Button, Chip, IconButton, Loading, Note, Row, Screen, SearchLink, Section, Sub, Text, Title, TopBar } from '../ui/kit';
import { color, space, type } from '../ui/tokens';

const MAX_ROWS = 3;
/** 다가오는 행사로 보여 주는 기간 (서버 상한 42일) */
const SOON_DAYS = 42;

export default function Home() {
  const me = useMe();
  if (me.isPending) {
    return <Loading />;
  }
  return me.data ? <MemberHome /> : <GuestHome />;
}

/** S-10 홈: 인사, 가장 가까운 예약, 다가오는 행사, 내 동아리, 남은 예약 */
function MemberHome() {
  const me = useMe().data!;
  const signedIn = me.status === 'ACTIVE';
  const upcoming = useMyReservations(signedIn);
  const myClubs = useMyClubs(signedIn);
  const clubs = myClubs.data?.items?.filter((c) => c.status === 'ACTIVE') ?? [];
  const applied = useAppliedEvents(signedIn).filter((e) => e.status === 'PUBLISHED');
  const invalidateEvents = useInvalidateEvents();
  const [next, ...rest] = upcoming.data?.items ?? [];
  const shortcut = useShortcut(clubs);
  const today = !!next && seoulDate(next.reservation.startsAt) === todaySeoul();
  const refresh = () => {
    void upcoming.refetch();
    void myClubs.refetch();
    void invalidateEvents();
  };
  return (
    <Screen>
      <TopBar
        brand
        title="SCENE."
        right={
          <>
            <IconButton icon="search" name="검색" onPress={() => router.push('/search')} />
            <Bell />
          </>
        }
      />
      <ScrollView style={{ flex: 1 }} showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.sm }} refreshControl={<RefreshControl refreshing={false} onRefresh={refresh} />}>
        <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.lg, paddingBottom: space.md }}>
          <View style={{ flex: 1, gap: space.xs }}>
            <Title>{`안녕하세요, ${me.nickname}님`}</Title>
            <Text style={[type.label, { color: color.sub }]}>{today ? '오늘 일정을 확인해 보세요.' : '오늘은 일정이 없어요.'}</Text>
          </View>
          <Avatar uri={me.profilePhoto?.thumbUrl} name={me.nickname} size={52} />
        </View>
        {upcoming.isSuccess ? <TodayCard next={next} showClub onReserve={shortcut ? () => router.push(shortcut.href) : undefined} /> : null}
        {shortcut ? (
          <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.sm }}>
            <View style={{ flex: 1 }}>
              <Row title="동방 예약" sub={shortcut.label} right={null} onPress={() => router.push(shortcut.href)} />
            </View>
            <Chip label="바꾸기" name="동방 예약 바로가기 바꾸기" onPress={() => router.push('/me/shortcut')} />
          </View>
        ) : null}
        <View>
          <Section title="다가오는 행사" right={<More onPress={() => router.navigate('/events')} />} />
          {applied.slice(0, MAX_ROWS).map((e) => (
            <ExploreRow key={e.eventId} card event={e} applied />
          ))}
          {applied.length < MAX_ROWS ? <SoonEvents skip={applied.map((e) => e.eventId)} /> : null}
        </View>
        <View>
          <Section title="내 동아리" right={clubs.length ? <More onPress={() => router.push('/me/clubs')} /> : undefined} />
          {clubs.map((c) => (
            <Row
              key={c.clubId}
              left={<Avatar uri={c.coverThumbUrl} name={c.name} />}
              title={c.name}
              sub={[c.school?.name, newPostsText(c)].filter(Boolean).join(', ') || undefined}
              right={<View style={{ maxWidth: 160 }}><Badge label={roleOf(c)} /></View>}
              onPress={() => router.navigate(`/club?clubId=${c.clubId}`)}
            />
          ))}
          {myClubs.isSuccess && !clubs.length ? <Row title="동아리 찾기" sub="이름, 학교로 검색" onPress={() => router.push('/clubs')} /> : null}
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

/** S-10B 둘러보는 사람의 홈: 다가오는 행사 · 동아리 */
function GuestHome() {
  const clubs = useClubSearch({ q: '' });
  const items = clubs.data?.pages[0]?.items ?? [];
  const total = clubs.data?.pages[0]?.total;
  const events = useSoon().data?.total;
  return (
    <Screen>
      <TopBar
        brand
        title="SCENE."
        right={
          <>
            <IconButton icon="search" name="검색" onPress={() => router.push('/search')} />
            <Bell />
          </>
        }
      />
      <ScrollView style={{ flex: 1 }} showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.sm }}>
        <View style={{ gap: space.sm, paddingBottom: space.sm }}>
          <Title>{'대학 댄스씬을\n한 곳에서'}</Title>
          <Sub>{events && total ? `행사 ${events}개와 동아리 ${total}개를 둘러볼 수 있어요.` : '로그인 없이 행사와 동아리를 둘러볼 수 있어요.'}</Sub>
        </View>
        <SearchLink label="행사, 동아리 이름, 학교 검색" onPress={() => router.push('/search')} />
        <View>
          <Section title="다가오는 행사" right={<More onPress={() => router.navigate('/events')} />} />
          <SoonEvents />
        </View>
        <View style={{ paddingBottom: space.lg }}>
          <Section title="동아리" right={<More onPress={() => router.push('/clubs')} />} />
          {clubs.isPending ? <ListLoading what="동아리를" left="round" /> : null}
          {items.slice(0, MAX_ROWS).map((c) => (
            <Row
              key={c.clubId}
              left={<Avatar uri={c.coverPhoto?.thumbUrl} name={c.name} />}
              title={c.name}
              sub={[c.school?.name, `부원 ${c.memberCount}명`].filter(Boolean).join(', ')}
              right={c.recruiting ? undefined : <Badge label="모집 마감" />}
              onPress={() => router.push(`/clubs/${c.clubId}`)}
            />
          ))}
        </View>
        <Button label="로그인하고 시작하기" onPress={() => router.push('/login')} />
      </ScrollView>
    </Screen>
  );
}

/** 매주 하는 수업이 늘 맨 위에 오지 않게 행사만 */
const EVENTS = withTab(NO_FILTER, 'event');
const useSoon = () => useEventWindow(todaySeoul(), SOON_DAYS, EVENTS);

/** 곧 열리는 공개 행사 몇 개. skip은 위에 이미 보인 신청한 행사 */
function SoonEvents({ skip = [] }: { skip?: string[] }) {
  const soon = useSoon();
  if (soon.isPending) return <ListLoading what="행사를" left="square" />;
  const now = Date.now();
  const items = (soon.data?.items ?? []).filter((e) => e.status === 'PUBLISHED' && Date.parse(e.startsAt) > now && !skip.includes(e.eventId));
  if (!items.length) return skip.length ? null : <Note>아직 다가오는 행사가 없어요.</Note>;
  return items.slice(0, MAX_ROWS - skip.length).map((e) => <ExploreRow key={e.eventId} card event={e} />);
}
