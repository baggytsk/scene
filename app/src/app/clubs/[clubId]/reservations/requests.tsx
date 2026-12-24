import { router } from 'expo-router';
import { FlatList } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { usePendingReservations, useResources } from '../../../../reservation/api';
import { personName } from '../../../../reservation/codes';
import { rangeLabel } from '../../../../reservation/seoul';
import { ListLoading } from '../../../../ui/blocks';
import { Badge, Empty, ErrorState, Note, Row, Section } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

/** S-48 예약 승인 대기 (시작 순). 승인 · 거절은 예약 상세에서. 승인하면 겹치는 다른 대기는 서버가 거절한다 */
export default function ReservationRequests() {
  const { clubId, club, perms } = useManaged();
  const approver = perms.has('RESERVATION_APPROVE');
  const list = usePendingReservations(clubId, approver);
  const resources = useResources(approver ? clubId : undefined);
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
              title={rangeLabel(r.startsAt, r.endsAt)}
              sub={[nameOf(r.resourceId), r.owner && personName(r.owner), r.participants.length ? `함께 ${r.participants.length}명` : undefined, r.memo].filter(Boolean).join(', ')}
              right={<Badge label="상세 보기" />}
              onPress={() => router.push(`/clubs/${clubId}/reservations/${r.reservationId}`)}
            />
          )}
          ListHeaderComponent={items.length ? <Section title={`승인 대기 ${items.length}건`} /> : undefined}
          ListEmptyComponent={<Empty title="기다리는 예약이 없어요">새 신청이 오면 알림으로 알려드려요.</Empty>}
          ListFooterComponent={items.length ? <Note>시작할 때까지 승인하지 않으면 저절로 거절돼요.</Note> : undefined}
          contentContainerStyle={{ paddingBottom: space.xxl }}
          refreshing={list.isRefetching}
          onRefresh={() => void list.refetch()}
        />
      )}
    </ManageScreen>
  );
}
