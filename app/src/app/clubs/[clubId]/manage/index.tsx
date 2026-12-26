import { router } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { canManage, useApplicants } from '../../../../club/api';
import { LeaveRow } from '../../../../club/LeaveRow';
import { useManaged } from '../../../../club/manage';
import { useManagedRows } from '../../../../event/creation';
import { useItems, useLoans } from '../../../../item/api';
import { usePendingReservations, useReturns } from '../../../../reservation/api';
import { Finished } from '../../../../ui/blocks';
import { ErrorText, Header, InfoRow, Loading, Screen, Section } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

/** S-42 동아리 관리. 내 권한에 맞는 항목만 보인다 */
export default function Manage() {
  const { clubId, club, perms, owner } = useManaged();
  const members = perms.has('MEMBER_MANAGE');
  const applicants = useApplicants(clubId, members);
  const approver = perms.has('RESERVATION_APPROVE');
  const pending = usePendingReservations(clubId, approver);
  const returns = useReturns(clubId, approver);
  const items = useItems(clubId, approver).data?.items.length ?? 0;
  // 승인할 것 + 늦은 것. 잘 쓰고 있는 대여는 할 일이 아니다
  const loans = (useLoans(clubId, approver && items > 0).data?.items ?? []).filter((l) => l.state !== 'OUT').length;
  const events = useManagedRows(perms.has('CLUB_MANAGE'));
  const go = (path: string) => () => router.push(`/clubs/${clubId}/manage/${path}`);

  if (club.isPending) return <Loading />;
  const waiting = applicants.data?.items?.length ?? 0;
  const requests = pending.data?.items?.length ?? 0;

  const written = returns.data?.items.filter((i) => i.state === 'WRITTEN').length ?? 0;

  return (
    <Screen>
      <Header title="동아리 관리" />
      <ErrorText>{club.error ? messageOf(club.error) : undefined}</ErrorText>
      {club.data && !canManage(club.data) ? <Finished icon="lock" title="운영진만 볼 수 있어요">동아리를 관리하는 역할이 있어야 해요.</Finished> : null}
      {club.data && canManage(club.data) ? (
        <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
          {members ? (
            <View>
              <Section title="부원" />
              <InfoRow label="가입 승인" badge={waiting ? String(waiting) : undefined} onPress={go('applications')} />
              <InfoRow label="역할, 권한 설정" onPress={go('roles')} />
              <InfoRow label="부원 목록" badge={`${club.data.memberCount}명`} onPress={() => router.push(`/clubs/${clubId}/members`)} />
              <InfoRow label="여러 명 역할 바꾸기" onPress={go('members')} />
              <InfoRow label="가입 방식" value={club.data.joinPolicy === 'AUTO' ? '바로 가입' : '승인 필요'} onPress={go('join')} />
              <InfoRow label="가입 질문" onPress={go('questions')} />
              <InfoRow label="기록" onPress={go('history')} />
            </View>
          ) : null}
          {approver || perms.has('RESOURCE_MANAGE') || perms.has('ITEM_MANAGE') || perms.has('CLUB_MANAGE') ? (
            <View>
              <Section title="운영" />
              {perms.has('RESOURCE_MANAGE') ? <InfoRow label="연습실, 사용 규칙" onPress={go('spaces')} /> : null}
              {perms.has('ITEM_MANAGE') ? <InfoRow label="물품" onPress={go('items')} /> : null}
              {approver ? (
                <>
                  <InfoRow label="예약 승인 대기" badge={requests ? String(requests) : undefined} onPress={() => router.push(`/clubs/${clubId}/reservations/requests`)} />
                  <InfoRow label="사용 후 기록" badge={written ? String(written) : undefined} onPress={() => router.push(`/clubs/${clubId}/reservations/returns`)} />
                  <InfoRow label="정기 예약" onPress={() => router.push(`/clubs/${clubId}/reservations/recurring`)} />
                  {items ? <InfoRow label="물품 대여" badge={loans ? String(loans) : undefined} onPress={go('loans')} /> : null}
                </>
              ) : null}
              {perms.has('CLUB_MANAGE') ? (
                <>
                  <InfoRow label="게시판 카테고리" onPress={go('categories')} />
                  <InfoRow label="동아리 정보" onPress={go('profile')} />
                  {events.ofClub(clubId) ? <InfoRow label="동아리 행사" onPress={go('events')} /> : null}
                </>
              ) : null}
            </View>
          ) : null}
          <View>
            <Section title="동아리 설정" />
            {perms.has('CLUB_MANAGE') ? <InfoRow label="모집 상태" value={club.data.recruiting ? '모집 중' : '모집 마감'} onPress={go('recruiting')} /> : null}
            {owner ? (
              <>
                <InfoRow label="소유자 이전" onPress={go('transfer')} />
                <InfoRow danger label="동아리 삭제" onPress={go('delete')} />
              </>
            ) : (
              <LeaveRow clubId={clubId} />
            )}
          </View>
        </ScrollView>
      ) : null}
    </Screen>
  );
}
