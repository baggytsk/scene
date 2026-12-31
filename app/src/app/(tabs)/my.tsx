import { router } from 'expo-router';
import { useEffect, useState } from 'react';
import { Pressable, ScrollView, View } from 'react-native';
import { usePendingCounts } from '../../admin/pendingCounts';
import { ApiError, messageOf } from '../../api/errors';
import { useMe, type Me } from '../../auth/session';
import { signOut } from '../../auth/signOut';
import { isWeb } from '../../auth/tokens';
import { useClubActivity } from '../../board/api';
import { useMyClubs, type MyClub } from '../../club/api';
import { ClubRow } from '../../club/ClubRow';
import { roleOf } from '../../club/members';
import { CONTACT_EMAIL, contactUs } from '../../contact';
import { useHostedEvents, useMarkedEvents, useMyApplications, useScraps } from '../../event/api';
import { useManagedRows } from '../../event/creation';
import { useNotificationSettings } from '../../notification/api';
import { useBlocks } from '../../report/api';
import { useShortcut } from '../../reservation/useShortcut';
import { IconRow, ListLoading, RetryLine } from '../../ui/blocks';
import { Avatar, Button, Empty, ErrorState, Note, Screen, Section, Sheet, Text, TopBar, afterSheet, useStacked } from '../../ui/kit';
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
  const [busy, setBusy] = useState(false);
  const [leaving, setLeaving] = useState(false);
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
  const blocksQuery = useBlocks(signedIn);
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
  const blocks = blocksQuery.data?.items.length;
  const inactiveReason =
    me.status === 'SUSPENDED'
      ? '이용이 정지된 동안에는 프로필 수정과 신청, 스크랩, 글 활동을 이용할 수 없어요.'
      : me.status === 'WITHDRAWAL_PENDING'
        ? '탈퇴가 진행 중인 동안에는 프로필 수정과 신청, 스크랩, 글 활동을 이용할 수 없어요.'
        : me.status === 'WITHDRAWN'
          ? '탈퇴한 계정이라 프로필 수정과 신청, 스크랩, 글 활동을 이용할 수 없어요.'
          : undefined;
  /** 역할, 동아리 닉네임 / 예약과 글과 댓글 수 */
  const subOf = (c: MyClub) => {
    const a = activity?.find((x) => x.clubId === c.clubId);
    return [[roleOf(c), c.nickname].filter(Boolean).join(', '), a && `예약 ${a.upcomingReservations}, 글 ${a.posts}, 댓글 ${a.comments}`].filter(Boolean).join('\n');
  };
  return (
    <ProfileShell><Screen wide={isWeb} tab>
      <TopBar title="프로필" />
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.md, paddingBottom: space.page }}>
        <View style={{ gap: space.lg }}>
          <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.lg }}>
            <Avatar uri={me.profilePhoto?.thumbUrl} name={me.nickname} size={wide ? 80 : 64} />
            <View style={{ flex: 1, gap: 4 }}>
              <Text accessibilityRole="header" style={type.personName}>
                {me.nickname}
              </Text>
              <Text style={[type.rowSub, { color: color.sub }]} numberOfLines={stacked ? undefined : 3}>
                {me.bio || (active[0] ? `${active[0].name} ${roleOf(active[0])}` : '프로필을 채워 보세요')}
              </Text>
            </View>
          </View>
          <View style={wide ? { width: 180 } : undefined}>
            <Button small variant="secondary" label="프로필 수정" disabled={!signedIn} onPress={() => router.push('/me/profile')} />
          </View>
          {inactiveReason ? <Note>{inactiveReason}</Note> : null}
        </View>
        {nav && signedIn ? (
          <View style={{ flexDirection: 'row', gap: space.md }}>
            <StatCard label="신청한 행사와 클래스" value={applied} unit="건" onPress={() => router.push('/me/applications')} />
            <StatCard label="스크랩한 행사와 클래스" value={scrapped} unit="건" onPress={() => router.push('/me/scraps')} />
            <StatCard label="내 동아리" value={active.length} unit="개" onPress={() => router.push('/club')} />
            {pending ? <StatCard label="가입 신청 현황" value={pending} unit="건" onPress={() => router.push('/me/clubs')} /> : null}
          </View>
        ) : null}
        <View>
          {nav && !managed.mine ? null : <Section title="내 활동" />}
          {nav ? null : (
            <IconRow
              icon="events"
              title={isWeb ? '신청한 행사와 클래스' : '내가 신청한 행사'}
              value={!signedIn ? '이용할 수 없어요' : applied && marked.data?.truncated ? `${applied}건 이상` : count(applied)}
              onPress={() => signedIn && router.push('/me/applications')}
            />
          )}
          {signedIn && applications.isError && !unsupported(applications.error) ? (
            <RetryLine what="신청한 행사를" onRetry={() => void (applications.hasNextPage ? applications.fetchNextPage() : applications.refetch())} />
          ) : null}
          {signedIn && marked.isError && !unsupported(marked.error) ? <RetryLine what="직접 표시한 행사를" onRetry={() => void marked.refetch()} /> : null}
          {nav ? null : (
            <IconRow
              icon="scrap"
              title={isWeb ? '스크랩한 행사와 클래스' : '스크랩한 행사'}
              value={!signedIn ? '이용할 수 없어요' : scrapped && scraps.data?.truncated ? `${scrapped}건 이상` : count(scrapped)}
              onPress={() => signedIn && router.push('/me/scraps')}
            />
          )}
          {signedIn && scraps.isError && !unsupported(scraps.error) ? <RetryLine what="스크랩한 행사를" onRetry={() => void scraps.refetch()} /> : null}
          {managed.mine ? <IconRow icon="ticket" title="내가 연 행사" value={count(hosted)} onPress={() => router.push('/me/events')} /> : null}
          {nav ? null : <IconRow icon="post" title={isWeb ? '내 활동' : '내 글 활동'} value={!signedIn ? '이용할 수 없어요' : count(posts, '개')} onPress={() => signedIn && router.push('/me/posts')} />}
          {signedIn && activityQuery.isError && !unsupported(activityQuery.error) ? <RetryLine what="글 활동을" onRetry={() => void activityQuery.refetch()} /> : null}
          {nav ? null : <IconRow icon="joined" title="가입 신청 현황" value={count(pending)} onPress={() => router.push('/me/clubs')} />}
          {signedIn && mine.isError && !clubs && !unsupported(mine.error) ? <RetryLine what="가입 신청 현황을" onRetry={() => void mine.refetch()} /> : null}
        </View>
        {active.length ? (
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
        {nav ? null : (
          <>
            <View>
              <Section title="설정" />
              <NotificationRow on={me.pushEnabled} />
              {active.length && !isWeb ? <ShortcutRow clubs={active} /> : null}
              <IconRow icon="block" title="차단 목록" value={count(blocks, '명')} onPress={() => router.push('/me/blocks')} />
              {signedIn && blocksQuery.isError && !unsupported(blocksQuery.error) ? <RetryLine what="차단 목록을" onRetry={() => void blocksQuery.refetch()} /> : null}
              <IconRow icon="shield" title="약관과 정책" onPress={() => router.push('/me/policies')} />
              <IconRow icon="mail" title="문의하기" value={CONTACT_EMAIL} onPress={() => contactUs('SCENE 문의')} />
            </View>
            {me.serviceAdmin ? (
              <View>
                <Section title="관리자" />
                <IconRow icon="review" title="처리할 일" value={waiting ? count(waiting.reviews + waiting.reports) : undefined} onPress={() => router.push('/admin')} />
              </View>
            ) : null}
          </>
        )}
        <View style={{ paddingTop: space.lg }}>
          <IconRow icon="logout" title="로그아웃" onPress={() => !busy && setLeaving(true)} />
          {signedIn && !nav ? <IconRow danger icon="trash" title="회원 탈퇴" onPress={() => router.push('/me/withdraw')} /> : null}
        </View>
      </ScrollView>
      {leaving ? (
        <Sheet title="로그아웃할까요?" message="다시 로그인하면 신청과 동아리 활동을 이어서 볼 수 있어요." onClose={() => setLeaving(false)}>
          <Button
            label="로그아웃하기"
            onPress={() => {
              setLeaving(false);
              setBusy(true);
              afterSheet(() => void signOut());
            }}
          />
          <Button variant="plain" label="계속 이용하기" onPress={() => setLeaving(false)} />
        </Sheet>
      ) : null}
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

/** 알림을 다 켰는지, 일부만 켰는지. 웹에서는 폰 알림을 받지 않아 적지 않는다 */
function NotificationRow({ on }: { on: boolean }) {
  const items = useNotificationSettings().data?.items;
  const value = isWeb ? undefined : !on ? '꺼짐' : items && (items.every((i) => i.enabled) ? '켜짐' : items.some((i) => i.enabled) ? '일부 켜짐' : '꺼짐');
  return <IconRow icon="bell" title="알림 설정" value={value} onPress={() => router.push('/me/notifications')} />;
}

function ShortcutRow({ clubs }: { clubs: MyClub[] }) {
  return <IconRow icon="home" title="홈 바로가기 설정" value={useShortcut(clubs).target?.label} onPress={() => router.push('/me/shortcut')} />;
}

/** 0이거나 아직 모르면 적지 않는다 */
const count = (n: number | undefined, unit = '건') => (n ? `${n}${unit}` : undefined);

/** 앞 서버에는 이 주소가 없어 다시 시도해도 소용없다 */
const unsupported = (error: unknown) => error instanceof ApiError && error.problem.status === 404;
