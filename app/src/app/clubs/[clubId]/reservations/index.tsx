import { router, useLocalSearchParams } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { myPermissions, useClub } from '../../../../club/api';
import { useMyReservations, usePendingReservations, useResources } from '../../../../reservation/api';
import { UpcomingList } from '../../../../reservation/UpcomingList';
import { Empty, ErrorText, Header, InfoRow, Loading, Row, Screen, Section, Sub } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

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
  const waiting = pending.data?.items?.length ?? 0;
  const here = (mine.data?.items ?? []).filter((u) => u.club.clubId === clubId);

  return (
    <Screen>
      <Header title="연습실 예약" />
      <ErrorText>{club.error ? messageOf(club.error) : undefined}</ErrorText>
      {club.data && !active ? <Empty>동아리 부원만 볼 수 있어요</Empty> : null}
      {active ? (
        <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.sm, paddingBottom: space.xxl }}>
          <View>
            <Section title="공간" />
            <ErrorText>{resources.error ? messageOf(resources.error) : undefined}</ErrorText>
            {spaces.map((s) => (
              <Row
                key={s.resourceId}
                title={s.name}
                sub={[
                  s.capacity ? `정원 ${s.capacity}명` : null,
                  s.approvalMode === 'AUTO' ? '바로 확정' : '승인 필요',
                  s.maxHours ? `1회 최대 ${s.maxHours}시간` : null,
                  `${s.bookingWindowDays}일 뒤까지`,
                ]
                  .filter(Boolean)
                  .join(', ')}
                onPress={() => router.push(`/clubs/${clubId}/reservations/spaces/${s.resourceId}`)}
              />
            ))}
            {resources.data && spaces.length === 0 ? <Sub>아직 등록된 공간이 없어요</Sub> : null}
          </View>
          <View>
            <Section title="내 예약" />
            {mine.isPending ? <Loading /> : <UpcomingList items={here} showClub={false} />}
          </View>
          {approver || perms.has('RESOURCE_MANAGE') ? (
            <View>
              <Section title="관리" />
              {approver ? (
                <>
                  <InfoRow label="예약 승인 대기" badge={waiting ? String(waiting) : undefined} onPress={() => router.push(`/clubs/${clubId}/reservations/requests`)} />
                  <InfoRow label="정기 예약" onPress={() => router.push(`/clubs/${clubId}/reservations/recurring`)} />
                </>
              ) : null}
              {perms.has('RESOURCE_MANAGE') ? <InfoRow label="연습실 관리" onPress={() => router.push(`/clubs/${clubId}/manage/spaces`)} /> : null}
            </View>
          ) : null}
        </ScrollView>
      ) : null}
    </Screen>
  );
}
