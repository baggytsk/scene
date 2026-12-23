import { router } from 'expo-router';
import { FlatList } from 'react-native';
import { messageOf } from '../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { usePendingReservations, useResources } from '../../../../../reservation/api';
import { Empty, ErrorText, HeaderAction, InfoRow, Row } from '../../../../../ui/kit';

/** S-45 연습 공간 관리 */
export default function Spaces() {
  const { clubId, club, perms } = useManaged();
  const approver = perms.has('RESERVATION_APPROVE');
  const requests = usePendingReservations(clubId, approver).data?.items?.length ?? 0;
  const list = useResources(clubId);

  return (
    <ManageScreen title="연습실 관리" club={club} need="RESOURCE_MANAGE" right={<HeaderAction label="+ 공간" onPress={() => router.push(`/clubs/${clubId}/manage/spaces/new`)} />}>
      <ErrorText>{list.error ? messageOf(list.error) : undefined}</ErrorText>
      <FlatList
        data={list.data?.items ?? []}
        keyExtractor={(r) => r.resourceId}
        renderItem={({ item: r }) => (
          <Row
            title={r.name}
            sub={[r.capacity ? `정원 ${r.capacity}명` : null, r.approvalMode === 'AUTO' ? '바로 확정' : '승인 필요', `${r.bookingWindowDays}일 뒤까지`, r.maxHours ? `1회 최대 ${r.maxHours}시간` : null]
              .filter(Boolean)
              .join(', ')}
            onPress={() => router.push(`/clubs/${clubId}/manage/spaces/${r.resourceId}`)}
          />
        )}
        ListFooterComponent={approver ? <InfoRow label="승인 대기" badge={requests ? `${requests}건` : undefined} onPress={() => router.push(`/clubs/${clubId}/reservations/requests`)} /> : undefined}
        ListEmptyComponent={list.isPending ? <Empty>불러오는 중…</Empty> : <Empty>아직 공간이 없어요</Empty>}
      />
    </ManageScreen>
  );
}
