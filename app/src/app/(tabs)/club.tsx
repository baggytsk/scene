import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { useClubSchedule, usePosts } from '../../board/api';
import { postSub, scheduleLabel } from '../../board/labels';
import { ClubFinder } from '../../club/ClubFinder';
import { canManage, roleOf, useClub, useLeave, useMyClubs, type MyClub } from '../../club/api';
import { CLUB_TYPES } from '../../club/codes';
import { useMyReservations } from '../../reservation/api';
import { STATUSES } from '../../reservation/codes';
import { seoulDate, soonLabel, todaySeoul } from '../../reservation/seoul';
import { Button, ErrorText, HeaderAction, InfoRow, Loading, Picked, Row, Screen, Section, Sheet, TopBar, confirm } from '../../ui/kit';
import { space } from '../../ui/tokens';

/**
 * 내 동아리 탭. 활동 동아리가 없으면 찾기(S-30), 있으면 S-34 자리.
 * 보는 동아리는 주소 ?clubId= 로 정하고, 없거나 목록에 없으면 첫 동아리.
 */
export default function ClubTab() {
  const me = useMe();
  const mine = useMyClubs(!!me.data);
  const params = useLocalSearchParams<{ clubId?: string }>();

  if (me.isPending || (me.data && mine.isPending)) {
    return <Loading />;
  }

  const items = mine.data?.items ?? [];
  const active = items.filter((c) => c.status === 'ACTIVE');
  const pending = items.filter((c) => c.status === 'PENDING');

  if (!me.data || active.length === 0) {
    return (
      <Screen>
        <ClubFinder
          header={
            <View>
              <TopBar title="동아리 찾기" />
              <ErrorText>{mine.error ? messageOf(mine.error) : undefined}</ErrorText>
              <PendingRows pending={pending} />
            </View>
          }
        />
      </Screen>
    );
  }

  const current = active.find((c) => c.clubId === params.clubId) ?? active[0];
  return <ClubHome current={current} active={active} pending={pending} />;
}

function PendingRows({ pending }: { pending: MyClub[] }) {
  return (
    <>
      {pending.map((c) => (
        <Row key={c.clubId} title={c.name} sub="승인 대기 중" onPress={() => router.push(`/clubs/${c.clubId}`)} />
      ))}
    </>
  );
}

/** S-34 내 동아리 홈 */
function ClubHome({ current, active, pending }: { current: MyClub; active: MyClub[]; pending: MyClub[] }) {
  const club = useClub(current.clubId);
  const leave = useLeave(current.clubId);
  const today = todaySeoul();
  const reservations = useMyReservations(true).data?.items ?? [];
  const [choosing, setChoosing] = useState(false);
  const id = current.clubId;
  const next = reservations.find((r) => r.club.clubId === id && seoulDate(r.reservation.startsAt) === today);

  const doLeave = async () => {
    if (await confirm('동아리를 나갈까요?', `${current.name}에서 나갑니다. 다시 들어오려면 가입 신청을 해야 해요.`, '나가기')) {
      await leave.mutateAsync().catch(() => undefined);
      router.setParams({ clubId: undefined });
    }
  };

  return (
    <Screen>
      <TopBar
        title={active.length + pending.length > 1 ? `${current.name} ▾` : current.name}
        onTitle={active.length + pending.length > 1 ? () => setChoosing(true) : undefined}
        right={canManage(club.data) ? <HeaderAction label="관리" onPress={() => router.push(`/clubs/${id}/manage`)} /> : null}
      />
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.lg }}>
        <View>
          {next ? (
            <Row
              title={`${soonLabel(next.reservation.startsAt)} ${next.reservation.memo ?? '예약'}`}
              sub={`${next.resourceName}, ${next.reservation.status === 'PENDING' ? STATUSES.PENDING : '내 예약'}`}
              onPress={() => router.push(`/clubs/${id}/reservations/${next.reservation.reservationId}`)}
            />
          ) : null}
          <InfoRow label="연습실 예약" onPress={() => router.push(`/clubs/${id}/reservations`)} />
          <InfoRow label="공지, 게시판" onPress={() => router.push(`/clubs/${id}/board`)} />
          <InfoRow label="부원" badge={club.data ? `${club.data.memberCount}명` : undefined} onPress={() => router.push(`/clubs/${id}/members`)} />
        </View>
        <Board clubId={id} />
        <View>
          <Section title="내 활동" />
          <InfoRow label="내 역할" value={roleOf(current)} />
          <InfoRow label="동아리 프로필" onPress={() => router.push(`/clubs/${id}/me`)} />
          <InfoRow label="동아리 소개" onPress={() => router.push(`/clubs/${id}`)} />
          <InfoRow label="다른 동아리 찾기" onPress={() => router.push('/clubs')} />
          <ErrorText>{leave.error ? messageOf(leave.error) : undefined}</ErrorText>
          {current.owner ? null : <Button variant="plain" label="동아리 나가기" onPress={doLeave} busy={leave.isPending} />}
        </View>
      </ScrollView>
      {choosing ? (
        <Sheet title="내 동아리" onClose={() => setChoosing(false)}>
          <ScrollView style={{ flexGrow: 0, flexShrink: 1 }}>
            {active.map((c) => (
              <Row
                key={c.clubId}
                title={c.name}
                sub={c.school?.name ?? CLUB_TYPES[c.type]}
                right={<Picked on={c.clubId === id} />}
                onPress={() => {
                  setChoosing(false);
                  router.setParams({ clubId: c.clubId });
                }}
              />
            ))}
            {pending.map((c) => (
              <Row
                key={c.clubId}
                title={c.name}
                sub="승인 대기 중"
                onPress={() => {
                  setChoosing(false);
                  router.push(`/clubs/${c.clubId}`);
                }}
              />
            ))}
          </ScrollView>
        </Sheet>
      ) : null}
    </Screen>
  );
}

const MAX_SCHEDULE = 3;

/** 고정 공지와 다가오는 공지 일정. 없으면 아무것도 그리지 않는다 */
function Board({ clubId }: { clubId: string }) {
  const pinned = usePosts(clubId).data?.pages[0]?.pinned ?? [];
  const schedule = useClubSchedule(clubId).data?.items.slice(0, MAX_SCHEDULE) ?? [];
  const open = (postId: string) => router.push(`/clubs/${clubId}/board/${postId}`);
  return (
    <>
      {pinned.length ? (
        <View>
          <Section title="공지" />
          {pinned.map((p) => (
            <Row key={p.postId} title={p.title} sub={postSub(p)} onPress={() => open(p.postId)} />
          ))}
        </View>
      ) : null}
      {schedule.length ? (
        <View>
          <Section title="다가오는 일정" />
          {schedule.map((x) => (
            <Row key={x.postId} title={x.title} sub={[scheduleLabel(x.schedule), x.schedule.place].filter(Boolean).join(', ')} onPress={() => open(x.postId)} />
          ))}
        </View>
      ) : null}
    </>
  );
}
