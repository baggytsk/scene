import { router, useFocusEffect, useLocalSearchParams } from 'expo-router';
import { useCallback, useState } from 'react';
import { BackHandler, RefreshControl, ScrollView, View, useWindowDimensions } from 'react-native';
import { messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { useClubSchedule, usePosts } from '../../board/api';
import { clockLabel, scheduleLabel } from '../../board/labels';
import { PostLine } from '../../board/PostRow';
import { ClubList } from '../../club/ClubList';
import { HeroPage } from '../../club/HeroPage';
import { ClubShell } from '../../club/ClubShell';
import { isWeb } from '../../auth/tokens';
import { WideProvider } from '../../ui/wide';
import { canManage, myPermissions, useApplicants, useClub, useInvalidateClub, useMyClubs, type MyClub } from '../../club/api';
import { newPostsText, roleOf } from '../../club/members';
import { clubPlace } from '../../club/codes';
import { useItems, useLoans } from '../../item/api';
import { TodayCard } from '../../reservation/TodayCard';
import { useMyReservations, usePendingReservations } from '../../reservation/api';
import { isToday, seoulDate, timeLabel } from '../../reservation/seoul';
import { ClubHead, DateLine, Divider, Finished, LinkRow, MenuRow, More, RetryLine, TileMenu, nearDay, wide } from '../../ui/blocks';
import { Badge, BoneRows, Button, ErrorState, Header, IconButton, Loading, Note, Screen, Section, Sheet, SheetMenuRow, Text, TopBar } from '../../ui/kit';
import { color, space, type } from '../../ui/tokens';
import { PENDING_LABEL } from '../../ui/words';

/**
 * 동아리 탭. 손님 S-34M, 가입한 곳이 없으면 S-34E, 있으면 목록 S-34B.
 * 동아리 홈(S-34)은 주소 ?clubId= 로 연다. 활동하는 동아리가 하나뿐이면 바로 그 홈을 열고, 뒤로를 누르면(?list=1) 목록
 */
export default function ClubTab() {
  const me = useMe();
  const mine = useMyClubs(me.data?.status === 'ACTIVE');
  const params = useLocalSearchParams<{ clubId?: string; list?: string }>();

  if (me.isPending || (me.data && mine.isPending)) {
    return <Loading />;
  }
  if (!me.data) {
    return (
      <Nothing
        title="로그인하면 내 동아리를 볼 수 있어요"
        first={{ label: '로그인하기', onPress: () => router.push('/login') }}
        second={{ label: '동아리 둘러보기', onPress: () => router.push('/clubs') }}
      />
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
  const current = params.clubId ? active.find((c) => c.clubId === params.clubId) : active.length === 1 && !params.list ? active[0] : undefined;
  if (current) {
    return <ClubHome key={current.clubId} current={current} />;
  }
  if (!items.some((c) => c.status !== 'INACTIVE')) {
    return (
      <Nothing
        create
        title="아직 가입한 동아리가 없어요"
        first={{ label: '동아리 찾기', onPress: () => router.push('/clubs') }}
        second={{ label: '동아리 만들기', onPress: () => router.push('/clubs/new') }}
      />
    );
  }
  return <ClubList items={items} onOpen={(clubId) => router.setParams({ clubId, list: undefined })} />;
}

type Go = { label: string; onPress: () => void };

/** S-34E 가입한 동아리 없음 · S-34M 손님 */
function Nothing({ title, create, first, second }: { title: string; /** 위에 만들기 버튼 */ create?: boolean; first: Go; second: Go }) {
  return (
    <Screen tab>
      <TopBar title="동아리" right={create ? <IconButton icon="plus" name="동아리 만들기" onPress={() => router.push('/clubs/new')} /> : undefined} />
      <ScrollView style={{ flex: 1 }} contentContainerStyle={{ flexGrow: 1 }}>
        <Finished
          icon="landmark"
          title={title}
          action={
            <>
              <Button {...first} />
              <Button variant="plain" {...second} />
            </>
          }
        />
      </ScrollView>
    </Screen>
  );
}

const MAX_POSTS = 3;
const MAX_SCHEDULE = 3;

/** S-34 동아리 홈 */
function ClubHome({ current }: { current: MyClub }) {
  const id = current.clubId;
  // 웹 넓은 화면에서는 게시판과 일정, 물품을 두 열로 나눈다. 메뉴는 서브 사이드바가 맡는다
  const windowWidth = useWindowDimensions().width;
  const columns = isWeb && windowWidth >= 1024;
  const club = useClub(id);
  const invalidate = useInvalidateClub();
  const perms = myPermissions(club.data);
  const booked = useMyReservations(true);
  const reservations = booked.data?.items ?? [];
  const next = reservations.find((r) => r.club.clubId === id && isToday(r.reservation));
  const applicants = useApplicants(id, perms.has('MEMBER_MANAGE')).data?.items?.length ?? 0;
  const approver = perms.has('RESERVATION_APPROVE');
  const requests = usePendingReservations(id, approver).data?.items?.length ?? 0;
  const items = useItems(id).data;
  const borrowed = items?.mine.filter((l) => l.state === 'OUT' || l.state === 'OVERDUE').length ?? 0;
  const loans = (useLoans(id, approver && !!items?.items.length).data?.items ?? []).filter((l) => l.state === 'PENDING').length;
  const posts = usePosts(id);
  const first = posts.data?.pages[0];
  // 고정 공지는 목록에도 또 온다
  const pinned = first?.pinned ?? [];
  const recent = [...pinned, ...(first?.items ?? []).filter((p) => !pinned.some((x) => x.postId === p.postId))].slice(0, MAX_POSTS);
  const scheduled = useClubSchedule(id).data?.items ?? [];
  const soon = scheduled[0];
  const [picking, setPicking] = useState(false);
  const reserve = perms.has('RESERVATION_CREATE');
  const open = (path: string) => () => router.push(`/clubs/${id}/${path}` as '/clubs');
  const timetable = open('reservations');

  const toList = useCallback(() => router.setParams({ clubId: undefined, list: '1' }), []);
  // Android의 뒤로도 목록으로
  useFocusEffect(
    useCallback(() => {
      const back = BackHandler.addEventListener('hardwareBackPress', () => {
        toList();
        return true;
      });
      return () => back.remove();
    }, [toList]),
  );

  if (!isWeb) {
    const schedule = scheduled.slice(0, MAX_SCHEDULE);
    const managing = canManage(club.data);
    const waiting = [
      { title: '가입 신청', count: applicants, go: open('manage/applications') },
      { title: '연습실 예약', count: requests, go: open('reservations/requests') },
      { title: '물품 대여', count: loans, go: open('manage/loans') },
    ].filter((w) => w.count);
    const total = waiting.reduce((sum, w) => sum + w.count, 0);
    return (
      <HeroPage
        tab
        photo={club.data?.coverPhoto?.url}
        preview={club.data?.coverPhoto?.thumbUrl ?? current.coverThumbUrl}
        name={current.name}
        sub={<Text style={[type.rowSub, { color: color.sub }]}>{[clubPlace(current), club.data && `부원 ${club.data.memberCount}명`].filter(Boolean).join(', ')}</Text>}
        onBack={toList}
        actions={managing ? [{ label: '관리', onPress: open('manage') }] : []}
        onRefresh={() => void invalidate(id)}
      >
        <TileMenu
          items={[
            { icon: 'events', label: '연습실 예약', onPress: timetable },
            { icon: 'post', label: '게시판', dot: newPostsText(current), onPress: open('board') },
            { icon: 'club', label: '부원', onPress: open('members') },
            { icon: 'item', label: '물품', onPress: open('items') },
            { icon: 'my', label: '내 활동', onPress: open('activity') },
          ]}
        />
        {total ? <LinkRow hot title="승인을 기다리는 신청" value={String(total)} onPress={waiting.length === 1 ? waiting[0].go : () => setPicking(true)} /> : null}
        <Divider />
        <View>
          <Section large title="일정" right={<More onPress={open('upcoming')} />} />
          {booked.isError && !booked.data ? <RetryLine what="내 예약을" onRetry={() => void booked.refetch()} /> : null}
          {next ? <DateLine date="오늘" title={`${timeLabel(next.reservation.startsAt)} ${next.reservation.memo || '연습실 예약'}`} sub={[next.resourceName, next.reservation.status === 'PENDING' && PENDING_LABEL].filter(Boolean).join(', ')} onPress={() => router.push(`/clubs/${id}/reservations/${next.reservation.reservationId}`)} /> : null}
          {schedule.map((x) => (
            <DateLine key={x.postId} date={nearDay(seoulDate(x.schedule.startsAt))} title={x.title} sub={[clockLabel(x.schedule), x.schedule.place].filter(Boolean).join(', ')} onPress={() => router.push(`/clubs/${id}/board/${x.postId}`)} />
          ))}
          {!next && !schedule.length && booked.data ? <Note>다가오는 일정이 없어요.</Note> : null}
        </View>
        <Divider />
        <View>
          <Section large title="게시판" right={<More onPress={open('board')} />} />
          {posts.isError && !posts.data ? <RetryLine what="글을" onRetry={() => void posts.refetch()} /> : null}
          {posts.data && !recent.length ? <Note>아직 글이 없어요.</Note> : null}
          {recent.map((p) => (
            <PostLine key={p.postId} clubId={id} post={p} />
          ))}
        </View>
        {picking ? (
          <Sheet title="승인을 기다리는 신청" onClose={() => setPicking(false)}>
            <View>
              {waiting.map((w) => (
                <SheetMenuRow
                  key={w.title}
                  label={w.title}
                  value={`${w.count}건`}
                  icon="next"
                  onPress={() => {
                    setPicking(false);
                    w.go();
                  }}
                />
              ))}
              <SheetMenuRow last label="닫기" onPress={() => setPicking(false)} />
            </View>
          </Sheet>
        ) : null}
      </HeroPage>
    );
  }
  return (
    <ClubShell clubId={id} active="home">
      <WideProvider>
    <Screen tab>
      <Header title="동아리" onBack={toList} right={canManage(club.data) ? <IconButton icon="filter" name="동아리 관리" onPress={open('manage')} /> : undefined} />
      <View style={wide.frame}>
        <ScrollView
          style={{ flex: 1 }}
          showsVerticalScrollIndicator={false}
          contentContainerStyle={[wide.content, { gap: space.xl, paddingBottom: space.page }]}
          refreshControl={<RefreshControl refreshing={false} onRefresh={() => void invalidate(id)} />}
        >
          <ClubHead
            photo={club.data?.coverPhoto?.url}
            preview={club.data?.coverPhoto?.thumbUrl ?? current.coverThumbUrl}
            name={current.name}
            sub={[clubPlace(current), club.data && `부원 ${club.data.memberCount}명`].filter(Boolean).join(', ')}
            right={<Badge label={roleOf(current)} />}
          />
          <TodayCard next={next} loading={isWeb && booked.isPending} onReserve={reserve ? timetable : undefined} />
          <View style={columns ? { flexDirection: 'row', alignItems: 'flex-start', gap: space.xxl } : { gap: space.xl }}>
          <View style={columns ? { flex: 1.4, minWidth: 0 } : undefined}>
            <Section title="게시판" right={<More onPress={open('board')} />} />
            {posts.isError && !posts.data ? <RetryLine what="글을" onRetry={() => void posts.refetch()} /> : null}
            {isWeb && posts.isPending ? <BoneRows count={MAX_POSTS} /> : null}
            {posts.data && !recent.length ? <Note>아직 글이 없어요.</Note> : null}
            {recent.map((p) => (
              <PostLine key={p.postId} clubId={id} post={p} />
            ))}
          </View>
          <View style={columns ? { flex: 1, minWidth: 0 } : undefined}>
            {isWeb && canManage(club.data) && applicants + requests + loans ? (
              <MenuRow icon="shield" title="승인 대기 중" sub={[applicants && `가입 신청 ${applicants}건`, requests && `예약 승인 ${requests}건`, loans && `물품 대여 ${loans}건`].filter(Boolean).join(', ')} badge="관리에서 확인" onPress={open('manage')} />
            ) : null}
            <MenuRow last={!items?.items.length} icon="schedule" title="다가오는 일정" sub={soon ? `${soon.title}, ${scheduleLabel(soon.schedule)}` : '공지 일정과 행사'} onPress={open('upcoming')} />
            {items?.items.length ? (
              <MenuRow last icon="item" title="물품 예약" sub={borrowed ? `대여 중 ${borrowed}건` : items.availableCount === undefined ? undefined : items.availableCount ? `빌릴 수 있는 물품 ${items.availableCount}개` : '지금 빌릴 수 있는 물품이 없어요'} badge={loans ? `${PENDING_LABEL} ${loans}건` : undefined} tone="strong" onPress={open('items')} />
            ) : null}
          </View>
          </View>
        </ScrollView>
      </View>
    </Screen>
      </WideProvider>
    </ClubShell>
  );
}
