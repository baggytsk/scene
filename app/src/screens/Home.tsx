import { router } from 'expo-router';
import type { ReactNode } from 'react';
import { ScrollView, View } from 'react-native';
import { useMe } from '../auth/session';
import { useClubSearch, useMyClubs } from '../club/api';
import { ClubRow } from '../club/ClubRow';
import { clubPlace, REGIONS } from '../club/codes';
import { newPostsText } from '../club/members';
import { useAppliedEvents, useAppliedStatus, useEventWindow, useInvalidateEvents } from '../event/api';
import { PosterCard } from '../event/ExploreRow';
import { NO_FILTER, withTab } from '../event/filter';
import { closingSoon, recommended } from '../event/sections';
import { Shortcuts } from '../home/Shortcuts';
import { TodayPlan, todayPlan } from '../home/TodayPlan';
import { Bell } from '../notification/Bell';
import { useMyReservations } from '../reservation/api';
import { todaySeoul } from '../reservation/seoul';
import { useShortcut } from '../reservation/useShortcut';
import { UpcomingList } from '../reservation/UpcomingList';
import { Divider, LinkRow, ListLoading, More, RetryLine } from '../ui/blocks';
import { Button, ErrorState, IconButton, Loading, Note, Screen, Section, Title, TopBar } from '../ui/kit';
import { color, radius, size, space } from '../ui/tokens';
import { PENDING_LABEL } from '../ui/words';
import { Pull } from '../ui/Pull';

const MAX_ROWS = 3;
/** 가로로 미는 포스터 수 */
const MAX_POSTERS = 8;
/** 홈에 보여 주는 내 동아리 수. 나머지는 동아리 탭에서 */
const MAX_CLUBS = 4;
/** 추천 행사로 보여 주는 기간 (서버 상한 42일) */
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

/** S-10 홈: 오늘 일정, 바로가기, 추천 행사, 남은 예약, 내 동아리 */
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
  // 앞 서버의 회원 정보에는 장르가 없다
  const genres = me.position?.genres ?? [];
  const planFailed = (upcoming.isError && !upcoming.data) || appliedStatus.failed;
  const retryPlan = () => {
    if (upcoming.isError) void upcoming.refetch();
    if (appliedStatus.failed) appliedStatus.retry();
  };
  const refresh = () => Promise.all([upcoming.refetch(), myClubs.refetch(), invalidateEvents()]);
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
      <ScrollView style={{ flex: 1, marginHorizontal: -space.page }} showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.part, paddingHorizontal: space.page, paddingBottom: space.xxl }} refreshControl={<Pull onRefresh={refresh} />}>
        <View style={{ gap: space.lg }}>
          {/* 예약이나 신청한 행사를 모르면 '없다'고 하지 않는다 */}
          {planFailed && !plan ? (
            <RetryLine what="오늘 일정을" onRetry={retryPlan} />
          ) : !plan && ((upcoming.isPending && signedIn) || appliedStatus.loading) ? (
            <View accessibilityLabel="오늘 일정을 불러오고 있어요" style={{ height: 60, borderRadius: radius.lg, backgroundColor: color.surface }} />
          ) : (
            <TodayPlan plan={plan} />
          )}
          {/* 가입한 동아리가 없으면 찾기로. 읽지 못했으면 다시 시도할 수 있는 동아리 탭으로 */}
          <Shortcuts reserve={{ ...(shortcut.target ?? { href: clubs.length || !myClubs.data ? '/club' : '/clubs' }), pending: signedIn && (myClubs.isPending || shortcut.pending) }} />
        </View>
        <Part title={genres.length ? '추천 행사' : '다가오는 행사'} right={<More onPress={() => router.navigate('/events')} />}>
          {/* 신청한 행사를 알기 전에는 고르지 않는다 (나왔다가 사라지거나, 신청한 것을 다시 권하지 않게) */}
          {appliedStatus.failed ? (
            <RetryLine what="행사를" onRetry={appliedStatus.retry} />
          ) : appliedStatus.loading ? (
            <RailLoading />
          ) : (
            <EventRail applied={applied.map((e) => e.eventId)} genres={genres} />
          )}
        </Part>
        {rest.length ? (
          <Part title="다가오는 예약">
            <UpcomingList items={rest} showClub={clubs.length > 1} limit={MAX_ROWS} />
          </Part>
        ) : null}
        <Part title="내 동아리" right={clubs.length ? <More onPress={() => router.navigate('/club?list=1')} /> : undefined}>
          {myClubs.isPending && signedIn ? <ListLoading what="동아리를" left="round" /> : null}
          {myClubs.isError && !myClubs.data ? <RetryLine what="동아리를" onRetry={() => void myClubs.refetch()} /> : null}
          {clubs.slice(0, MAX_CLUBS).map((c) => (
            <ClubRow
              key={c.clubId}
              name={c.name}
              photo={c.coverThumbUrl}
              sub={clubPlace(c)}
              {...(c.pendingApprovals ? { badge: `${PENDING_LABEL} ${c.pendingApprovals}건`, tone: 'strong' as const } : { badge: newPostsText(c), tone: 'new' as const })}
              onPress={() => router.navigate(`/club?clubId=${c.clubId}`)}
            />
          ))}
          {myClubs.isSuccess && !clubs.length ? (
            <>
              <LinkRow title="동아리 찾기" onPress={() => router.push('/clubs')} />
              <LinkRow title="동아리 만들기" onPress={() => router.push('/clubs/new')} />
            </>
          ) : null}
        </Part>
      </ScrollView>
    </Screen>
  );
}

/** S-10B 둘러보는 사람의 홈: 다가오는 행사 · 동아리 */
function GuestHome() {
  const clubs = useClubSearch({ q: '' });
  const invalidateEvents = useInvalidateEvents();
  const items = clubs.data?.pages[0]?.items ?? [];
  return (
    <Screen tab footer={<Button label="로그인하고 시작하기" onPress={() => router.push('/login')} />}>
      <HomeBar />
      <ScrollView style={{ flex: 1, marginHorizontal: -space.page }} showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.part, paddingHorizontal: space.page, paddingBottom: space.lg }} refreshControl={<Pull onRefresh={() => Promise.all([clubs.refetch(), invalidateEvents()])} />}>
        <View style={{ paddingTop: space.sm }}>
          <Title>{'대학 댄스씬을\n한 곳에서'}</Title>
        </View>
        <Part title="다가오는 행사" right={<More onPress={() => router.navigate('/events')} />}>
          <EventRail />
        </Part>
        <Part title="동아리" right={<More onPress={() => router.push('/clubs')} />}>
          {clubs.isPending ? <ListLoading what="동아리를" left="round" /> : null}
          {clubs.isError && !clubs.data ? <RetryLine what="동아리를" onRetry={() => void clubs.refetch()} /> : null}
          {clubs.data && !items.length ? <Note>아직 등록된 동아리가 없어요.</Note> : null}
          {items.slice(0, MAX_ROWS).map((c) => (
            <ClubRow key={c.clubId} name={c.name} photo={c.coverPhoto?.thumbUrl} sub={c.school?.name ?? REGIONS[c.region]} onPress={() => router.push(`/clubs/${c.clubId}`)} />
          ))}
        </Part>
      </ScrollView>
    </Screen>
  );
}

function Part({ title, right, children }: { title: string; right?: ReactNode; children: ReactNode }) {
  return (
    <>
      <Divider />
      <View>
        <Section large title={title} right={right} />
        {children}
      </View>
    </>
  );
}

/** 매주 하는 수업이 늘 맨 위에 오지 않게 행사만 */
const EVENTS = withTab(NO_FILTER, 'event');
const useSoon = () => useEventWindow(todaySeoul(), SOON_DAYS, EVENTS);

/** 옆으로 미는 포스터 줄. 장르를 골랐으면 추천 순, 아니면 마감이 가까운 순 */
function EventRail({ applied = [], genres = [] }: { applied?: string[]; genres?: readonly string[] }) {
  const soon = useSoon();
  if (soon.isPending) return <RailLoading />;
  if (!soon.data) return <RetryLine what="행사를" onRetry={() => void soon.refetch()} />;
  const rows = soon.data.items ?? [];
  const items = genres.length ? recommended(rows, applied, genres, MAX_POSTERS) : closingSoon(rows, applied, MAX_POSTERS);
  if (!items.length) return <Note>지금 신청할 수 있는 행사가 없어요.</Note>;
  return (
    <ScrollView horizontal showsHorizontalScrollIndicator={false} style={{ marginHorizontal: -space.page }} contentContainerStyle={{ gap: space.md, paddingHorizontal: space.page }}>
      {items.map((e) => (
        <PosterCard key={e.eventId} event={e} width={size.posterRail} dated />
      ))}
    </ScrollView>
  );
}

function RailLoading() {
  return (
    <View accessibilityLabel="행사를 불러오고 있어요" accessibilityState={{ busy: true }} style={{ flexDirection: 'row', gap: space.md, overflow: 'hidden', marginRight: -space.page }}>
      {[0, 1, 2].map((i) => (
        <View key={i} style={{ width: size.posterRail, height: (size.posterRail * 4) / 3, borderRadius: radius.md, backgroundColor: color.fill }} />
      ))}
    </View>
  );
}
