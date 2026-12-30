import { router } from 'expo-router';
import type { ComponentProps } from 'react';
import { ScrollView, View, useWindowDimensions } from 'react-native';
import { isWeb } from '../../../../auth/tokens';
import { messageOf } from '../../../../api/errors';
import { usePostCategories } from '../../../../board/api';
import { canManage, useApplicants, useJoinQuestions, useKnowsNewFields } from '../../../../club/api';
import { LeaveRow } from '../../../../club/LeaveRow';
import { NoAccess, useManaged } from '../../../../club/manage';
import { useManagedRows } from '../../../../event/creation';
import { useItems, useLoans } from '../../../../item/api';
import { usePendingReservations, useReturns } from '../../../../reservation/api';
import { MenuRow } from '../../../../ui/blocks';
import { Chip, ErrorState, Header, Loading, Screen, Section } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

type Line = ComponentProps<typeof MenuRow>;
const count = (n: number) => (n ? String(n) : undefined);

/** S-42 동아리 관리. 내 권한에 맞는 항목만 보인다 */
export default function Manage() {
  const windowWidth = useWindowDimensions().width;
  const columns = isWeb && windowWidth > 1023;
  const { clubId, club, perms, owner } = useManaged(); 
  const members = perms.has('MEMBER_MANAGE');
  const approver = perms.has('RESERVATION_APPROVE');
  const itemManager = perms.has('ITEM_MANAGE');
  const editor = perms.has('CLUB_MANAGE');
  const applicants = useApplicants(clubId, members);
  // 앞 서버에 없는 화면은 들어가는 줄도 숨긴다. 기록과 소유자 이전은 앞 서버에도 있다
  const knowsNew = useKnowsNewFields(clubId);
  const questions = useJoinQuestions(clubId, members && knowsNew).data;
  const pending = usePendingReservations(clubId, approver);
  const returns = useReturns(clubId, approver);
  const itemList = useItems(clubId, approver || itemManager).data;
  const items = itemList?.items.length ?? 0;
  // 승인할 것 + 늦은 것. 잘 쓰고 있는 대여는 할 일이 아니다
  const loans = (useLoans(clubId, approver && items > 0).data?.items ?? []).filter((l) => l.state !== 'OUT').length;
  const categories = usePostCategories(clubId, editor && knowsNew).data;
  const events = useManagedRows(editor);
  const go = (path: string) => () => router.push(`/clubs/${clubId}/manage/${path}`);
  const reservations = (path: string) => () => router.push(`/clubs/${clubId}/reservations/${path}`);

  if (club.isPending) return <Loading />;
  const data = club.data;
  if (!data || !canManage(data)) {
    return (
      <Screen>
        <Header title="동아리 관리" />
        {data ? <NoAccess clubId={clubId} /> : <ErrorState message={messageOf(club.error)} onRetry={() => void club.refetch()} />}
      </Screen>
    );
  }

  const people: Line[] = [];
  if (members) {
    people.push(
      { icon: 'check', title: '가입 승인', badge: count(applicants.data?.items?.length ?? 0), tone: 'strong', onPress: go('applications') },
      { icon: 'shield', title: '역할, 권한 설정', onPress: go('roles') },
      { icon: 'club', title: '부원 목록', sub: `${data.memberCount}명`, onPress: () => router.push(`/clubs/${clubId}/members`) },
      { icon: 'my', title: '여러 명 역할 바꾸기', onPress: go('members') },
      { icon: 'lock', title: '가입 방식', sub: data.joinPolicy === 'AUTO' ? '바로 가입' : '승인 필요', onPress: go('join') },
    );
    if (knowsNew) people.push({ icon: 'comment', title: '가입 질문 설정', sub: questions ? (questions.items?.length ? `질문 ${questions.items.length}개` : '더한 질문 없음') : undefined, onPress: go('questions') });
    people.push(
      { icon: 'clock', title: '기록', onPress: go('history') },
    );
  }
  const work: Line[] = [];
  if (perms.has('RESOURCE_MANAGE')) work.push({ icon: 'place', title: '연습실 관리', onPress: go('spaces') });
  if (itemManager) work.push({ icon: 'item', title: '물품 관리', sub: itemList ? (items ? `물품 ${items}개` : '등록된 물품 없음') : undefined, onPress: go('items') });
  if (approver) {
    work.push(
      { icon: 'check', title: '예약 승인 대기', badge: count(pending.data?.items?.length ?? 0), tone: 'strong', onPress: reservations('requests') },
      { icon: 'camera', title: '사용 후 기록', badge: count(returns.data?.items.filter((i) => i.state === 'WRITTEN').length ?? 0), tone: 'strong', onPress: reservations('returns') },
      { icon: 'schedule', title: '정기 예약', onPress: reservations('recurring') },
    );
    if (items) work.push({ icon: 'item', title: '물품 대여', badge: count(loans), tone: 'strong', onPress: go('loans') });
  }
  if (editor) {
    if (knowsNew) work.push({ icon: 'list', title: '게시판 카테고리', sub: categories ? ['기본 2개', categories.items?.length ? `직접 만든 ${categories.items.length}개` : ''].filter(Boolean).join(', ') : undefined, onPress: go('categories') });
    if (events.ofClub(clubId)) work.push({ icon: 'events', title: '동아리 행사', onPress: go('events') });
  }
  const settings: Line[] = [];
  if (editor) {
    settings.push({ icon: 'landmark', title: '동아리 정보', onPress: go('profile') }, { icon: 'megaphone', title: '모집 상태', sub: data.recruiting ? '모집 중' : '모집하지 않아요', onPress: go('recruiting') });
  }
  if (owner) {
    settings.push({ icon: 'my', title: '소유자 이전', onPress: go('transfer') }, { icon: 'trash', title: '동아리 삭제', danger: true, last: true, onPress: go('delete') });
  }

  // 웹 관리 탭: 권한 있는 업무만, 개수도 볼 수 있는 것만 센다. 아래 묶음 메뉴는 그대로 둔다
  const tabs: { label: string; tag?: string; onPress: () => void }[] = [
    ...(members ? [{ label: '가입 신청', tag: count(applicants.data?.items?.length ?? 0), onPress: go('applications') }] : []),
    ...(approver ? [{ label: '예약 승인', tag: count(pending.data?.items?.length ?? 0), onPress: reservations('requests') }] : []),
    { label: '부원', onPress: () => router.push(`/clubs/${clubId}/members`) },
    ...(members ? [{ label: '역할과 권한', onPress: go('roles') }] : []),
    ...(perms.has('RESOURCE_MANAGE') ? [{ label: '공간', onPress: go('spaces') }] : []),
    ...(itemManager ? [{ label: '물품', onPress: go('items') }] : []),
    ...(editor ? [{ label: '동아리 정보', onPress: go('profile') }] : []),
  ];

  return (
    <Screen>
      <Header title="동아리 관리" />
      {isWeb ? (
        <View style={{ flexDirection: 'row', gap: 8, flexWrap: 'wrap' }}>
          {tabs.map((t) => (
            <Chip key={t.label} label={t.label} tag={t.tag} name={t.tag ? `${t.label}, ${t.tag}건` : t.label} onPress={t.onPress} />
          ))}
        </View>
      ) : null}
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.xl, paddingBottom: space.xxl }}>
        <View style={columns ? { flexDirection: 'row', alignItems: 'flex-start', gap: space.xxl } : { gap: space.xl }}>
        <Group title="부원" lines={people} columns={columns} />
        <Group title="운영" lines={work} columns={columns} />
        <View style={columns ? { flex: 1, minWidth: 0 } : undefined}>
          <Section title="동아리" />
          {settings.map((l) => (
            <MenuRow key={l.title} {...l} />
          ))}
          {owner ? null : <LeaveRow clubId={clubId} />}
        </View>
        </View>
      </ScrollView>
    </Screen>
  );
}

function Group({ title, lines, columns }: { title: string; lines: Line[]; columns?: boolean }) {
  if (!lines.length) return null;
  return (
    <View style={columns ? { flex: 1, minWidth: 0 } : undefined}>
      <Section title={title} />
      {lines.map((l, i) => (
        <MenuRow key={l.title} last={i === lines.length - 1} {...l} />
      ))}
    </View>
  );
}
