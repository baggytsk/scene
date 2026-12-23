import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { Pressable, ScrollView, View } from 'react-native';
import { messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { useClubSchedule, usePosts } from '../../board/api';
import { postSub, scheduleLabel } from '../../board/labels';
import { ClubFinder } from '../../club/ClubFinder';
import { canManage, useClub, useLeave, useMyClubs, type MyClub } from '../../club/api';
import { CLUB_TYPES } from '../../club/codes';
import { Button, ErrorText, Loading, Picked, Row, Screen, Section, Sub, Title, confirm } from '../../ui/kit';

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
            <View style={{ gap: 8 }}>
              <Title>동아리 찾기</Title>
              {!me.data ? <Sub>로그인하면 내 동아리가 보여요</Sub> : null}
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
  const [choosing, setChoosing] = useState(false);
  const id = current.clubId;

  const doLeave = async () => {
    if (await confirm('동아리를 나갈까요?', `${current.name}에서 나갑니다. 다시 들어오려면 가입 신청을 해야 해요.`, '나가기')) {
      await leave.mutateAsync().catch(() => undefined);
      router.setParams({ clubId: undefined });
    }
  };

  return (
    <Screen>
      <Pressable accessibilityRole="button" onPress={() => setChoosing((v) => !v)} disabled={active.length < 2}>
        <Title>
          {current.name}
          {active.length > 1 ? ' ▾' : ''}
        </Title>
      </Pressable>
      {choosing ? (
        <View>
          {active.map((c) => (
            <Row
              key={c.clubId}
              title={c.name}
              sub={c.school?.name ?? CLUB_TYPES[c.type]}
              right={c.clubId === id ? <Picked on /> : undefined}
              onPress={() => {
                setChoosing(false);
                router.setParams({ clubId: c.clubId });
              }}
            />
          ))}
          <PendingRows pending={pending} />
        </View>
      ) : null}
      <ScrollView contentContainerStyle={{ gap: 4 }}>
        <Sub>
          {current.owner ? '소유자' : (current.role?.name ?? '')}
          {club.data ? ` · 부원 ${club.data.memberCount}명` : ''}
        </Sub>
        <Row title="연습실 · 예약" onPress={() => router.push(`/clubs/${id}/reservations`)} />
        <Row title="공지 · 게시판" onPress={() => router.push(`/clubs/${id}/board`)} />
        <Row title="부원" onPress={() => router.push(`/clubs/${id}/members`)} />
        <Row title="내 동아리 프로필" onPress={() => router.push(`/clubs/${id}/me`)} />
        <Row title="동아리 소개 보기" onPress={() => router.push(`/clubs/${id}`)} />
        {canManage(club.data) ? <Row title="관리" onPress={() => router.push(`/clubs/${id}/manage`)} /> : null}
        <Board clubId={id} />
        <ErrorText>{leave.error ? messageOf(leave.error) : undefined}</ErrorText>
        {current.owner ? (
          <Sub>소유자를 넘긴 뒤 나갈 수 있어요</Sub>
        ) : (
          <Button variant="plain" label="동아리 나가기" onPress={doLeave} busy={leave.isPending} />
        )}
      </ScrollView>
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
      {pinned.length ? <Section title="공지" /> : null}
      {pinned.map((p) => (
        <Row key={p.postId} title={p.title} sub={postSub(p)} onPress={() => open(p.postId)} />
      ))}
      {schedule.length ? <Section title="다가오는 일정" /> : null}
      {schedule.map((s) => (
        <Row key={s.postId} title={s.title} sub={[scheduleLabel(s.schedule), s.schedule.place].filter(Boolean).join(' · ')} onPress={() => open(s.postId)} />
      ))}
    </>
  );
}
