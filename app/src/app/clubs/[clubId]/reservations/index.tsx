import { router, useLocalSearchParams } from 'expo-router';
import { ScrollView } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { myPermissions, useClub } from '../../../../club/api';
import { useMyReservations, usePendingReservations, useResources } from '../../../../reservation/api';
import { UpcomingList } from '../../../../reservation/UpcomingList';
import { Empty, ErrorText, Header, Loading, Row, Screen, Sub } from '../../../../ui/kit';

/** 예약 홈: 공간 목록 · 이 동아리 내 일정 · (권한자) 승인 대기 · 정기 예약 · 공간 관리 */
export default function Reservations() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const club = useClub(clubId);
  const active = club.data?.myMembership?.status === 'ACTIVE';
  const resources = useResources(active ? clubId : undefined);
  const mine = useMyReservations(active);
  const perms = myPermissions(club.data);
  const approver = active && perms.has('RESERVATION_APPROVE');
  const pending = usePendingReservations(clubId, approver);

  if (club.isPending) return <Loading />;
  const spaces = resources.data?.items ?? [];
  const here = (mine.data?.items ?? []).filter((u) => u.club.clubId === clubId);

  return (
    <Screen>
      <Header title={club.data ? `${club.data.name} 연습실` : '연습실'} />
      <ErrorText>{club.error ? messageOf(club.error) : undefined}</ErrorText>
      {club.data && !active ? <Empty>동아리 부원만 볼 수 있어요</Empty> : null}
      {active ? (
        <ScrollView contentContainerStyle={{ gap: 8, paddingBottom: 24 }}>
          {approver ? (
            <>
              <Row
                title="예약 승인 대기"
                sub={pending.data?.items?.length ? `대기 ${pending.data.items.length}건` : '대기 없음'}
                onPress={() => router.push(`/clubs/${clubId}/reservations/requests`)}
              />
              <Row title="정기 예약" onPress={() => router.push(`/clubs/${clubId}/reservations/recurring`)} />
            </>
          ) : null}
          {perms.has('RESOURCE_MANAGE') ? (
            <Row title="연습 공간 관리" onPress={() => router.push(`/clubs/${clubId}/manage/spaces`)} />
          ) : null}
          <Sub>공간</Sub>
          <ErrorText>{resources.error ? messageOf(resources.error) : undefined}</ErrorText>
          {spaces.map((s) => (
            <Row
              key={s.resourceId}
              title={s.name}
              sub={[s.approvalMode === 'AUTO' ? '바로 확정' : '승인 필요', s.capacity ? `정원 ${s.capacity}명` : null].filter(Boolean).join(' · ')}
              onPress={() => router.push(`/clubs/${clubId}/reservations/spaces/${s.resourceId}`)}
            />
          ))}
          {resources.data && spaces.length === 0 ? <Sub>아직 등록된 공간이 없어요</Sub> : null}
          <Sub>내 일정</Sub>
          {mine.isPending ? <Loading /> : <UpcomingList items={here} showClub={false} />}
        </ScrollView>
      ) : null}
    </Screen>
  );
}
