import { router } from 'expo-router';
import { FlatList } from 'react-native';
import { messageOf } from '../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { usePendingReservations, useResources } from '../../../../../reservation/api';
import { openText } from '../../../../../reservation/hours';
import { monthDay } from '../../../../../reservation/seoul';
import { ListLoading } from '../../../../../ui/blocks';
import { Empty, ErrorText, FAB_SPACE, FloatingButton, InfoRow, Row } from '../../../../../ui/kit';

/** S-45 연습 공간 관리 */
export default function Spaces() {
  const { clubId, club, perms } = useManaged();
  const approver = perms.has('RESERVATION_APPROVE');
  const requests = usePendingReservations(clubId, approver).data?.items?.length ?? 0;
  const list = useResources(clubId);

  return (
    <ManageScreen title="연습실 관리" club={club} need="RESOURCE_MANAGE">
      <ErrorText>{list.error ? messageOf(list.error) : undefined}</ErrorText>
      <FlatList
        data={list.data?.items ?? []}
        keyExtractor={(r) => r.resourceId}
        renderItem={({ item: r }) => (
          <Row
            title={r.name}
            sub={[r.maintenance ? `점검 중, ${monthDay(r.maintenance.endsOn)}까지` : null, r.capacity ? `정원 ${r.capacity}명` : null, r.approvalMode === 'AUTO' ? '바로 예약' : '승인 필요', r.maxHours ? `최대 ${r.maxHours}시간` : null, openText(r)]
              .filter(Boolean)
              .join(', ')}
            onPress={() => router.push(`/clubs/${clubId}/manage/spaces/${r.resourceId}`)}
          />
        )}
        ListFooterComponent={approver ? <InfoRow label="예약 승인 대기" badge={requests ? `${requests}건` : undefined} onPress={() => router.push(`/clubs/${clubId}/reservations/requests`)} /> : undefined}
        ListEmptyComponent={list.isPending ? <ListLoading what="공간을" /> : <Empty title="아직 공간이 없어요">연습실을 추가하면 부원이 예약할 수 있어요.</Empty>}
        contentContainerStyle={{ paddingBottom: FAB_SPACE }}
      />
      <FloatingButton label="공간 추가" onPress={() => router.push(`/clubs/${clubId}/manage/spaces/new`)} />
    </ManageScreen>
  );
}
