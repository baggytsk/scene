import { router, useLocalSearchParams, type Href } from 'expo-router';
import { Pressable, ScrollView, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { useClubActivity, useClubSchedule, usePosts } from '../../board/api';
import { ClubFinder } from '../../club/ClubFinder';
import { LeaveRow } from '../../club/LeaveRow';
import { canManage, myPermissions, useApplicants, useClub, useMyClubs, type MyClub } from '../../club/api';
import { newPostsText, roleOf } from '../../club/members';
import { clubPlace } from '../../club/codes';
import { UpcomingRow, upcomingOf } from '../../club/upcoming';
import { useItems, useLoans } from '../../item/api';
import { TodayCard } from '../../reservation/TodayCard';
import { useMyReservations, usePendingReservations, useTodayReservations } from '../../reservation/api';
import { seoulDate, todaySeoul } from '../../reservation/seoul';
import { Band, ClubHead, Finished, More, RoundMenu } from '../../ui/blocks';
import { Badge, Button, ErrorState, InfoRow, Loading, Row, Screen, Section, Text, TopBar } from '../../ui/kit';
import { color, radius, size, space, type } from '../../ui/tokens';

/**
 * 내 동아리 탭. 비로그인은 찾기(S-30), 가입한 곳이 없으면 S-34E, 있으면 S-34.
 * 보는 동아리는 주소 ?clubId= 로 정하고, 없거나 목록에 없으면 첫 동아리.
 */
export default function ClubTab() {
  const me = useMe();
  const mine = useMyClubs(me.data?.status === 'ACTIVE');
  const params = useLocalSearchParams<{ clubId?: string }>();

  if (me.isPending || (me.data && mine.isPending)) {
    return <Loading />;
  }
  if (!me.data) {
    return (
      <Screen tab>
        <ClubFinder header={<TopBar title="동아리 찾기" />} />
      </Screen>
    );
  }
  if (!mine.data) {
    return (
      <Screen tab>
        <TopBar title="동아리" />
        <ErrorState message={messageOf(mine.error)} onRetry={() => void mine.refetch()} />
      </Screen>
    );
  }

  const items = mine.data.items ?? [];
  const active = items.filter((c) => c.status === 'ACTIVE');
  if (active.length === 0) {
    return <NoClub pending={items.filter((c) => c.status === 'PENDING')} />;
  }
  return <ClubHome current={active.find((c) => c.clubId === params.clubId) ?? active[0]} />;
}

/** S-34E 가입한 동아리 없음 */
function NoClub({ pending }: { pending: MyClub[] }) {
  return (
    <Screen tab>
      <TopBar title="동아리" />
      <ScrollView contentContainerStyle={{ gap: space.md, paddingBottom: space.xxl }}>
        {pending.map((c) => (
          <Row key={c.clubId} title={c.name} sub="운영진이 확인하고 있어요" right={<Badge label="승인 대기" />} onPress={() => router.push(`/clubs/${c.clubId}`)} />
        ))}
        <Finished
          icon="club"
          title="아직 가입한 동아리가 없어요"
          action={
            <>
              <Button label="동아리 찾기" onPress={() => router.push('/clubs')} />
              <Button variant="plain" label="동아리 만들기" onPress={() => router.push('/clubs/new')} />
            </>
          }
        >
          동아리를 찾아 가입하거나 직접 만들어 보세요.
        </Finished>
      </ScrollView>
    </Screen>
  );
}

const MAX_UPCOMING = 3;

/** S-34 내 동아리 홈 */
function ClubHome({ current }: { current: MyClub }) {
  const id = current.clubId;
  const club = useClub(id);
  const top = useSafeAreaInsets().top;
  const perms = myPermissions(club.data);
  const reservations = (useMyReservations(true).data?.items ?? []).filter((r) => r.club.clubId === id);
  const today = todaySeoul();
  const todays = reservations.filter((r) => seoulDate(r.reservation.startsAt) === today);
  // 우리 동아리의 오늘 확정 예약 전부. 앞 서버에서는 내 것만 센다
  const everyone = useTodayReservations(id).data?.items.length;
  const activity = useClubActivity(true).data?.items.find((a) => a.clubId === id);
  const applicants = useApplicants(id, perms.has('MEMBER_MANAGE')).data?.items?.length ?? 0;
  const requests = usePendingReservations(id, perms.has('RESERVATION_APPROVE')).data?.items?.length ?? 0;
  const items = useItems(id).data;
  const borrowed = items?.mine.filter((l) => l.state === 'OUT' || l.state === 'OVERDUE').length ?? 0;
  const loans = (useLoans(id, perms.has('RESERVATION_APPROVE') && !!items?.items.length).data?.items ?? []).filter((l) => l.state === 'PENDING').length;
  const waiting = [
    { count: applicants, label: '가입 신청', path: 'manage/applications' },
    { count: requests, label: '예약 승인', path: 'reservations/requests' },
    { count: loans, label: '물품 대여', path: 'manage/loans' },
  ].filter((w) => w.count);
  const pinned = usePosts(id).data?.pages[0]?.pinned ?? [];
  const schedule = useClubSchedule(id).data?.items ?? [];
  const upcoming = upcomingOf({ pinned, schedule }).slice(0, MAX_UPCOMING);
  const members = club.data ? `부원 ${club.data.memberCount}명` : undefined;
  const timetable = () => router.push(`/clubs/${id}/reservations`);

  return (
    <Screen bare tab>
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.lg, paddingTop: top, paddingBottom: space.xxl }}>
        <ClubHead
          low
          photo={club.data?.coverPhoto?.url}
          preview={club.data?.coverPhoto?.thumbUrl ?? current.coverThumbUrl}
          name={current.name}
          sub={[clubPlace(current), members, roleOf(current) === '부원' ? undefined : roleOf(current)].filter(Boolean).join(', ')}
          onName={() => router.push(`/clubs/switch?clubId=${id}`)}
          right={
            canManage(club.data) ? (
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="동아리 관리"
                onPress={() => router.push(`/clubs/${id}/manage`)}
                style={{ minWidth: 64, height: size.touch, borderRadius: radius.pill, backgroundColor: color.primary, alignItems: 'center', justifyContent: 'center' }}
              >
                <Text style={[type.captionStrong, { color: color.onPrimary }]}>관리</Text>
              </Pressable>
            ) : undefined
          }
        />
        <TodayCard next={todays[0]} onReserve={perms.has('RESERVATION_CREATE') ? timetable : undefined} />
        <RoundMenu
          items={[
            { icon: 'events', label: perms.has('RESERVATION_CREATE') ? '연습실 예약' : '일정 보기', sub: (everyone ?? todays.length) ? `오늘 ${everyone ?? todays.length}건` : '오늘 없음', onPress: timetable },
            { icon: 'schedule', label: '동아리 일정', sub: '다가오는 일정', onPress: () => router.push(`/clubs/${id}/upcoming`) },
            { icon: 'megaphone', label: '공지, 게시판', sub: newPostsText(current) ?? (pinned.length ? `고정 ${pinned.length}개` : undefined), onPress: () => router.push(`/clubs/${id}/board`) },
            { icon: 'club', label: '부원', sub: club.data ? `${club.data.memberCount}명` : undefined, onPress: () => router.push(`/clubs/${id}/members`) },
            // 물품이 없는 동아리에는 보이지 않는다
            ...(items?.items.length ? [{ icon: 'item' as const, label: '물품', sub: borrowed ? `대여 중 ${borrowed}건` : `${items.items.length}개`, onPress: () => router.push(`/clubs/${id}/items`) }] : []),
          ]}
        />
        {waiting.length ? (
          <Band
            ink
            title={`승인 대기 ${waiting.reduce((sum, w) => sum + w.count, 0)}건`}
            sub={waiting.map((w) => `${w.label} ${w.count}건`).join(', ')}
            onPress={() => router.push(waiting.length > 1 ? `/clubs/${id}/manage` : (`/clubs/${id}/${waiting[0].path}` as Href))}
          />
        ) : null}
        {upcoming.length ? (
          <View>
            <Section title="다가오는 것" right={<More onPress={() => router.push(`/clubs/${id}/upcoming`)} />} />
            {upcoming.map((item) => (
              <UpcomingRow key={item.key} clubId={id} item={item} />
            ))}
          </View>
        ) : null}
        <View>
          <Section title="내 정보" />
          {activity ? <InfoRow label="내 활동" value={`예약 ${activity.upcomingReservations}, 글 ${activity.posts}, 댓글 ${activity.comments}`} onPress={() => router.push(`/clubs/${id}/activity`)} /> : null}
          <InfoRow label="동아리 프로필" onPress={() => router.push(`/clubs/${id}/me`)} />
          <InfoRow label="동아리 소개" onPress={() => router.push(`/clubs/${id}`)} />
          {current.owner ? null : <LeaveRow clubId={id} />}
        </View>
      </ScrollView>
    </Screen>
  );
}
