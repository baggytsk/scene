import { router } from 'expo-router';
import type { ReactNode } from 'react';
import { RefreshControl, ScrollView, View } from 'react-native';
import { useMe } from '../auth/session';
import { useClubSearch, useMyClubs } from '../club/api';
import { REGIONS } from '../club/codes';
import { newPostsText, roleOf } from '../club/members';
import { useAppliedEvents, useAppliedStatus, useEventWindow, useInvalidateEvents } from '../event/api';
import { EventLine } from '../event/ExploreRow';
import { NO_FILTER, withTab } from '../event/filter';
import { marksOf, type Mark } from '../event/display';
import { closingSoon } from '../event/sections';
import { Shortcuts } from '../home/Shortcuts';
import { TodayPlan, todayPlan } from '../home/TodayPlan';
import { Bell } from '../notification/Bell';
import { useMyReservations } from '../reservation/api';
import { todaySeoul } from '../reservation/seoul';
import { useShortcut } from '../reservation/useShortcut';
import { UpcomingList } from '../reservation/UpcomingList';
import { ListLoading, More, RetryLine } from '../ui/blocks';
import { Avatar, Badge, Button, ErrorState, IconButton, Loading, Note, Row, Screen, Section, Title, TopBar } from '../ui/kit';
import { color, space } from '../ui/tokens';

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

function HomeBar() {
  return (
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
  );
}

/** S-10 홈: 인사, 오늘 일정, 바로가기, 마감이 가까운 행사, 내 동아리, 남은 예약 */
function MemberHome() {
  const me = useMe().data!;
  const signedIn = me.status === 'ACTIVE';
  const upcoming = useMyReservations(signedIn);
  const myClubs = useMyClubs(signedIn);
  const soon = useSoon();
  const clubs = myClubs.data?.items?.filter((c) => c.status === 'ACTIVE') ?? [];
  const applied = useAppliedEvents(signedIn);
  const appliedStatus = useAppliedStatus(signedIn);
  const invalidateEvents = useInvalidateEvents();
  const shortcut = useShortcut(clubs);
  const plan = todayPlan(upcoming.data?.items ?? [], applied);
  const rest = (upcoming.data?.items ?? []).filter(({ reservation: r }) => r.reservationId !== plan?.key);
  const planFailed = (upcoming.isError && !upcoming.data) || appliedStatus.failed;
  const retryPlan = () => {
    if (upcoming.isError) void upcoming.refetch();
    if (appliedStatus.failed) appliedStatus.retry();
  };
  const refresh = () => {
    void upcoming.refetch();
    void myClubs.refetch();
    void invalidateEvents();
  };
  if (signedIn && [upcoming, myClubs, soon].every((q) => q.isError && !q.data)) {
    return (
      <Screen tab>
        <HomeBar />
        <ErrorState title="홈을 불러오지 못했어요" onRetry={refresh} />
      </Screen>
    );
  }
  return (
    <Screen tab>
      <HomeBar />
      <ScrollView style={{ flex: 1 }} showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.xl, paddingBottom: space.page }} refreshControl={<RefreshControl refreshing={false} onRefresh={refresh} />}>
        <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.lg, paddingTop: space.sm }}>
          <View style={{ flex: 1 }}>
            <Title>{`안녕하세요, ${me.nickname}님`}</Title>
          </View>
          <Avatar uri={me.profilePhoto?.thumbUrl} name={me.nickname} size={58} />
        </View>
        {/* 예약이나 신청한 행사를 모르면 '없다'고 하지 않는다 */}
        {planFailed && !plan ? (
          <RetryLine what="오늘 일정을" onRetry={retryPlan} />
        ) : !plan && ((upcoming.isPending && signedIn) || appliedStatus.loading) ? (
          <View accessibilityLabel="오늘 일정을 불러오고 있어요" style={{ height: 94, borderRadius: 24, backgroundColor: color.surface }} />
        ) : (
          <TodayPlan plan={plan} />
        )}
        {/* 가입한 동아리가 없으면 찾기로. 읽지 못했으면 다시 시도할 수 있는 동아리 탭으로 */}
        <Shortcuts reserve={{ ...(shortcut.target ?? { href: clubs.length || !myClubs.data ? '/club' : '/clubs' }), pending: signedIn && (myClubs.isPending || shortcut.pending) }} />
        <Part title="다가오는 행사" right={<More onPress={() => router.navigate('/events')} />}>
          {/* 신청한 행사를 알기 전에는 고르지 않는다 (나왔다가 사라지거나, 신청한 것을 다시 권하지 않게) */}
          {appliedStatus.failed ? (
            <RetryLine what="행사를" onRetry={appliedStatus.retry} />
          ) : appliedStatus.loading ? (
            <ListLoading what="행사를" left="poster" />
          ) : (
            <SoonEvents applied={applied.map((e) => e.eventId)} />
          )}
        </Part>
        <Part title="내 동아리" right={clubs.length ? <More onPress={() => router.navigate('/club?list=1')} /> : undefined}>
          {myClubs.isPending && signedIn ? <ListLoading what="동아리를" left="round" /> : null}
          {myClubs.isError && !myClubs.data ? <RetryLine what="동아리를" onRetry={() => void myClubs.refetch()} /> : null}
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
        </Part>
        {rest.length ? (
          <Part title="다가오는 예약">
            <UpcomingList items={rest} showClub limit={MAX_ROWS} />
          </Part>
        ) : null}
      </ScrollView>
    </Screen>
  );
}

/** S-10B 둘러보는 사람의 홈: 다가오는 행사 · 동아리 */
function GuestHome() {
  const clubs = useClubSearch({ q: '' });
  const items = clubs.data?.pages[0]?.items ?? [];
  return (
    <Screen tab footer={<Button label="로그인하고 시작하기" onPress={() => router.push('/login')} />}>
      <HomeBar />
      <ScrollView style={{ flex: 1 }} showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.xl, paddingBottom: space.lg }}>
        <View style={{ paddingTop: space.sm }}>
          <Title>{'대학 댄스씬을\n한 곳에서'}</Title>
        </View>
        <Part title="다가오는 행사" right={<More onPress={() => router.navigate('/events')} />}>
          <SoonEvents guest />
        </Part>
        <Part title="동아리" right={<More onPress={() => router.push('/clubs')} />}>
          {clubs.isPending ? <ListLoading what="동아리를" left="round" /> : null}
          {clubs.isError && !clubs.data ? <RetryLine what="동아리를" onRetry={() => void clubs.refetch()} /> : null}
          {clubs.data && !items.length ? <Note>아직 등록된 동아리가 없어요.</Note> : null}
          {items.slice(0, MAX_ROWS).map((c) => (
            <Row
              key={c.clubId}
              left={<Avatar uri={c.coverPhoto?.thumbUrl} name={c.name} />}
              title={c.name}
              sub={c.school?.name ?? REGIONS[c.region]}
              onPress={() => router.push(`/clubs/${c.clubId}`)}
            />
          ))}
        </Part>
      </ScrollView>
    </Screen>
  );
}

function Part({ title, right, children }: { title: string; right?: ReactNode; children: ReactNode }) {
  return (
    <View>
      <Section large title={title} right={right} />
      {children}
    </View>
  );
}

/** 매주 하는 수업이 늘 맨 위에 오지 않게 행사만 */
const EVENTS = withTab(NO_FILTER, 'event');
const useSoon = () => useEventWindow(todaySeoul(), SOON_DAYS, EVENTS);

/** 홈의 줄은 좁아서 '오늘 신청 마감'을 줄여 쓴다 */
const shortToday = (b?: Mark) => (b?.label === '오늘 신청 마감' ? { ...b, label: '오늘 마감' } : b);

/** 신청 마감이 가까운 행사 몇 개. 손님에게는 배지 대신 장소 */
function SoonEvents({ applied = [], guest }: { applied?: string[]; guest?: boolean }) {
  const soon = useSoon();
  if (soon.isPending) return <ListLoading what="행사를" left="poster" />;
  if (!soon.data) return <RetryLine what="행사를" onRetry={() => void soon.refetch()} />;
  const items = closingSoon(soon.data.items ?? [], applied, MAX_ROWS);
  if (!items.length) return <Note>지금 신청할 수 있는 행사가 없어요.</Note>;
  return items.map((e) => <EventLine key={e.eventId} event={e} place={guest} plain={guest} mark={guest ? undefined : shortToday(marksOf(e)[0])} />);
}
