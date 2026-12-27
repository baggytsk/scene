import { router } from 'expo-router';
import { FlatList, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { usePendingReservations, useRecentDecisions, useResources } from '../../../../reservation/api';
import { personName } from '../../../../reservation/codes';
import { monthDay, rangeLabel, seoulDate } from '../../../../reservation/seoul';
import { Finished, ListLoading } from '../../../../ui/blocks';
import { Badge, Button, ErrorState, Note, Row, Section } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

/** S-48 예약 승인 대기 (시작 순). 승인 · 거절은 예약 상세에서. 승인하면 겹치는 다른 대기는 서버가 거절한다 */
export default function ReservationRequests() {
  const { clubId, club, perms } = useManaged();
  const approver = perms.has('RESERVATION_APPROVE');
  const list = usePendingReservations(clubId, approver);
  const resources = useResources(approver ? clubId : undefined);
  const recent = useRecentDecisions(clubId, approver).data?.items ?? [];
  const nameOf = (id: string) => resources.data?.items?.find((r) => r.resourceId === id)?.name;
  const items = list.data?.items ?? [];

  return (
    <ManageScreen title="예약 승인" club={club} need="RESERVATION_APPROVE">
      {list.isPending ? (
        <ListLoading what="예약을" />
      ) : !list.data ? (
        <ErrorState message={messageOf(list.error)} onRetry={() => void list.refetch()} />
      ) : (
        <FlatList
          data={items}
          keyExtractor={(r) => r.reservationId}
          renderItem={({ item: r }) => (
            <Row
              lines={2}
              subLines={3}
              title={[nameOf(r.resourceId), r.memo].filter(Boolean).join(', ') || '예약 신청'}
              sub={[rangeLabel(r.startsAt, r.endsAt), r.owner && personName(r.owner), r.participants.length ? `함께 ${r.participants.length}명` : undefined].filter(Boolean).join(', ')}
              onPress={() => router.push(`/clubs/${clubId}/reservations/${r.reservationId}`)}
            />
          )}
          ListHeaderComponent={items.length ? <Section title={`승인 대기 ${items.length}건`} /> : undefined}
          ListEmptyComponent={<Finished icon="schedule" title="승인 대기 중인 예약이 없어요" action={<Button variant="secondary" label="동아리 관리로 돌아가기" onPress={() => router.dismissTo(`/clubs/${clubId}/manage`)} />} />}
          ListFooterComponent={
            <View style={{ gap: space.lg }}>
              {items.length ? <Note>시작할 때까지 승인하지 않으면 저절로 거절돼요.</Note> : null}
              {recent.length ? (
                <View>
                  <Section title="최근 처리" />
                  {recent.map(({ reservation: r, resourceName, decidedAt }) => {
                    const ok = r.status === 'CONFIRMED';
                    return (
                      <Row
                        key={r.reservationId}
                        title={resourceName}
                        subLines={3}
                        sub={[rangeLabel(r.startsAt, r.endsAt), r.owner && personName(r.owner), decidedAt && `${monthDay(seoulDate(decidedAt))} ${ok ? '승인' : '거절'}`, r.rejectReason].filter(Boolean).join(', ')}
                        right={<Badge label={ok ? '승인됨' : '거절됨'} tone={ok ? 'strong' : 'default'} />}
                        onPress={() => router.push(`/clubs/${clubId}/reservations/${r.reservationId}`)}
                      />
                    );
                  })}
                  <Note>최근 7일에 처리한 신청이에요.</Note>
                </View>
              ) : null}
            </View>
          }
          contentContainerStyle={{ paddingBottom: space.xxl }}
          refreshing={list.isRefetching}
          onRefresh={() => void list.refetch()}
        />
      )}
    </ManageScreen>
  );
}
