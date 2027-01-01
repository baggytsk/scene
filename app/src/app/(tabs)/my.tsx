import { router } from 'expo-router';
import { useEffect } from 'react';
import { Pressable, ScrollView, View } from 'react-native';
import { usePendingCounts } from '../../admin/pendingCounts';
import { ApiError, messageOf } from '../../api/errors';
import { useMe, type Me } from '../../auth/session';
import { isWeb } from '../../auth/tokens';
import { useClubActivity } from '../../board/api';
import { useMyClubs, type MyClub } from '../../club/api';
import { ClubRow } from '../../club/ClubRow';
import { GENRES } from '../../club/codes';
import { roleOf } from '../../club/members';
import { useHostedEvents, useMarkedEvents, useMyApplications, useScraps } from '../../event/api';
import { useManagedRows } from '../../event/creation';
import { useLogout } from '../../me/LogoutSheet';
import { Divider, IconRow, LinkRow, ListLoading, RetryLine } from '../../ui/blocks';
import { Avatar, Button, Empty, ErrorState, IconButton, Note, Screen, Section, Text, TopBar, useStacked } from '../../ui/kit';
import { color, radius, space, type } from '../../ui/tokens';
import { ProfileShell, useProfileNav, useWebWide } from '../../me/ProfileShell';

/** S-50 프로필 */
export default function My() {
  const me = useMe();
  if (me.data) return <Profile me={me.data} />;
  return (
    <ProfileShell><Screen wide={isWeb} tab>
      <TopBar title="프로필" />
      {me.isPending ? (
        <ListLoading what="프로필을" left="round" />
      ) : me.isError ? (
        <ErrorState title="프로필을 불러오지 못했어요" message={messageOf(me.error)} onRetry={() => void me.refetch()} />
      ) : (
        <Empty icon="my" title="로그인이 필요해요" action={<Button label="로그인하기" onPress={() => router.push('/login')} />}>
          로그인하면 신청한 행사와 동아리 활동을 볼 수 있어요.
        </Empty>
      )}
    </Screen></ProfileShell>
  );
}

function Profile({ me }: { me: Me }) {
  const logout = useLogout();
  const stacked = useStacked();
  const wide = useWebWide();
  // 왼쪽 네비가 있으면 같은 메뉴(내 활동 · 설정 · 관리자 · 탈퇴)를 본문에 또 두지 않고 수치만 보인다
  const nav = useProfileNav();
  const signedIn = me.status === 'ACTIVE';
  const mine = useMyClubs(signedIn);
  const clubs = mine.data?.items;
  const applications = useMyApplications('UPCOMING', signedIn);
  const marked = useMarkedEvents('UPCOMING', signedIn);
  const scraps = useScraps('UPCOMING', signedIn);
  const managed = useManagedRows(signedIn);
  const hosted = useHostedEvents('UPCOMING', signedIn).data?.items.length;
  const activityQuery = useClubActivity(signedIn);
  const activity = activityQuery.data?.items;
  const waiting = usePendingCounts(signedIn && me.serviceAdmin).data;
  const { hasNextPage, isFetchingNextPage, isError: applicationsError, fetchNextPage } = applications;
  // 첫 쪽만 세면 상한에 걸린다. 끝까지 받아 직접 표시한 행사와 겹치는 것을 빼고 센다
  useEffect(() => {
    if (signedIn && hasNextPage && !isFetchingNextPage && !applicationsError) void fetchNextPage();
  }, [signedIn, hasNextPage, isFetchingNextPage, applicationsError, fetchNextPage]);

  const active = clubs?.filter((c) => c.status === 'ACTIVE') ?? [];
  const pending = clubs?.filter((c) => c.status === 'PENDING').length;
  const posts = activity?.reduce((sum, a) => sum + a.posts + a.comments, 0);
  const appliedIds = new Set<string>();
  for (const a of applications.data?.pages.flatMap((p) => p.items) ?? []) if (a.status === 'APPLIED') appliedIds.add(a.event.eventId);
  for (const e of marked.data?.items ?? []) appliedIds.add(e.eventId);
  const appliedReady = signedIn && !!applications.data && !applications.hasNextPage && !!marked.data;
  const applied = appliedReady ? appliedIds.size : undefined;
  const scrapped = scraps.data?.items.length;
  const inactiveReason =
    me.status === 'SUSPENDED'
      ? '이용이 정지된 동안에는 프로필 수정과 신청, 스크랩, 글 활동을 이용할 수 없어요.'
      : me.status === 'WITHDRAWAL_PENDING'
        ? '탈퇴가 진행 중인 동안에는 프로필 수정과 신청, 스크랩, 글 활동을 이용할 수 없어요.'
        : me.status === 'WITHDRAWN'
          ? '탈퇴한 계정이라 프로필 수정과 신청, 스크랩, 글 활동을 이용할 수 없어요.'
          : undefined;
  // 한 줄 소개, 장르, 동아리. 비어 있으면 그 줄이 없다
  const genres = me.position?.genres ?? [];
  const about = [me.bio, me.position && (genres.map((g) => GENRES[g]).join(', ') || '장르를 아직 고르지 않았어요'), active.map((c) => c.name).join(', ')].filter((v): v is string => !!v);
  /** 역할, 동아리 닉네임 / 예약과 글과 댓글 수 */
  const subOf = (c: MyClub) => {
    const a = activity?.find((x) => x.clubId === c.clubId);
    return [[roleOf(c), c.nickname].filter(Boolean).join(', '), a && `예약 ${a.upcomingReservations}, 글 ${a.posts}, 댓글 ${a.comments}`].filter(Boolean).join('\n');
  };
  return (
    <ProfileShell><Screen wide={isWeb} tab>
      <TopBar title="프로필" right={nav ? undefined : <IconButton icon="gear" name="설정" onPress={() => router.push('/me/settings')} />} />
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: nav ? space.md : space.lg, paddingBottom: space.xxl }}>
        <View style={{ gap: space.lg }}>
          <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.lg }}>
            <Avatar uri={me.profilePhoto?.thumbUrl} name={me.nickname} size={nav ? (wide ? 80 : 64) : 72} />
            <View style={{ flex: 1, gap: nav ? 4 : 2 }}>
              <Text accessibilityRole="header" style={nav ? type.personName : type.title}>
                {me.nickname}
              </Text>
              {nav ? (
                <Text style={[type.rowSub, { color: color.sub }]} numberOfLines={stacked ? undefined : 3}>
                  {me.bio || (active[0] ? `${active[0].name} ${roleOf(active[0])}` : '프로필을 채워 보세요')}
                </Text>
              ) : (
                about.map((line) => (
                  <Text key={line} style={[type.rowSub, { color: color.sub }]} numberOfLines={stacked ? undefined : 2}>
                    {line}
                  </Text>
                ))
              )}
            </View>
          </View>
          <View style={wide ? { width: 180 } : undefined}>
            <Button small variant="secondary" label="프로필 수정" disabled={!signedIn} onPress={() => router.push('/me/profile')} />
          </View>
          {inactiveReason ? <Note>{inactiveReason}</Note> : null}
        </View>
        {nav ? null : <View style={{ paddingTop: space.xs }}><Divider flat /></View>}
        {nav && signedIn ? (
          <View style={{ flexDirection: 'row', gap: space.md }}>
            <StatCard label="신청한 행사와 클래스" value={applied} unit="건" onPress={() => router.push('/me/applications')} />
            <StatCard label="스크랩한 행사와 클래스" value={scrapped} unit="건" onPress={() => router.push('/me/scraps')} />
            <StatCard label="내 동아리" value={active.length} unit="개" onPress={() => router.push('/club')} />
            {pending ? <StatCard label="가입 신청 현황" value={pending} unit="건" onPress={() => router.push('/me/clubs')} /> : null}
          </View>
        ) : null}
        <View>
          {nav && managed.mine ? <Section title="내 활동" /> : null}
          {nav ? null : <LinkRow title="신청한 행사" value={!signedIn ? '이용할 수 없어요' : applied && marked.data?.truncated ? `${applied} 이상` : count(applied, '')} onPress={() => signedIn && router.push('/me/applications')} />}
          {signedIn && applications.isError && !unsupported(applications.error) ? (
            <RetryLine what="신청한 행사를" onRetry={() => void (applications.hasNextPage ? applications.fetchNextPage() : applications.refetch())} />
          ) : null}
          {signedIn && marked.isError && !unsupported(marked.error) ? <RetryLine what="직접 표시한 행사를" onRetry={() => void marked.refetch()} /> : null}
          {nav ? null : <LinkRow title="스크랩한 행사" value={!signedIn ? '이용할 수 없어요' : scrapped && scraps.data?.truncated ? `${scrapped} 이상` : count(scrapped, '')} onPress={() => signedIn && router.push('/me/scraps')} />}
          {signedIn && scraps.isError && !unsupported(scraps.error) ? <RetryLine what="스크랩한 행사를" onRetry={() => void scraps.refetch()} /> : null}
          {!managed.mine ? null : nav ? <IconRow icon="ticket" title="내가 연 행사" value={count(hosted)} onPress={() => router.push('/me/events')} /> : <LinkRow title="내가 연 행사" value={count(hosted, '')} onPress={() => router.push('/me/events')} />}
          {nav ? null : <LinkRow title="내 글과 댓글" value={!signedIn ? '이용할 수 없어요' : count(posts, '')} onPress={() => signedIn && router.push('/me/posts')} />}
          {signedIn && activityQuery.isError && !unsupported(activityQuery.error) ? <RetryLine what="글 활동을" onRetry={() => void activityQuery.refetch()} /> : null}
          {nav ? null : <LinkRow title="가입 신청 현황" value={count(pending, '')} onPress={() => router.push('/me/clubs')} />}
          {signedIn && mine.isError && !clubs && !unsupported(mine.error) ? <RetryLine what="가입 신청 현황을" onRetry={() => void mine.refetch()} /> : null}
          {me.serviceAdmin && !nav ? <LinkRow hot title="관리자" value={waiting ? count(waiting.reviews + waiting.reports, '') : undefined} onPress={() => router.push('/admin')} /> : null}
        </View>
        {nav && active.length ? (
          <View>
            <Section title="내 동아리" />
            <View style={wide ? { flexDirection: 'row', flexWrap: 'wrap', columnGap: space.xl } : undefined}>
              {active.map((c) => (
                <View key={c.clubId} style={wide ? { flexBasis: 300, flexGrow: 1 } : undefined}>
                  <ClubRow name={c.name} photo={c.coverThumbUrl} sub={subOf(c)} onPress={() => router.push(`/clubs/${c.clubId}/activity`)} />
                </View>
              ))}
            </View>
          </View>
        ) : null}
        {nav ? (
          <View style={{ paddingTop: space.lg }}>
            <IconRow icon="logout" title="로그아웃" onPress={logout.ask} />
          </View>
        ) : null}
      </ScrollView>
      {logout.sheet}
    </Screen></ProfileShell>
  );
}

/** 웹 프로필 위 요약 수치. 값은 아래 목록 줄과 같은 자료를 쓴다 */
function StatCard({ label, value, unit, onPress }: { label: string; value?: number; unit: string; onPress: () => void }) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={`${label} ${value ?? 0}${unit} 보기`}
      onPress={onPress}
      style={({ pressed }) => ({ flex: 1, gap: space.xs, padding: space.lg, borderRadius: radius.lg, backgroundColor: pressed ? color.fill : color.surface })}
    >
      <Text style={[type.caption, { color: color.sub }]} numberOfLines={2}>
        {label}
      </Text>
      <Text style={type.number}>{value === undefined ? '-' : `${value}${unit}`}</Text>
      <Text style={[type.captionStrong, { color: color.sub }]}>보기</Text>
    </Pressable>
  );
}

/** 0이거나 아직 모르면 적지 않는다 */
const count = (n: number | undefined, unit = '건') => (n ? `${n}${unit}` : undefined);

/** 앞 서버에는 이 주소가 없어 다시 시도해도 소용없다 */
const unsupported = (error: unknown) => error instanceof ApiError && error.problem.status === 404;
