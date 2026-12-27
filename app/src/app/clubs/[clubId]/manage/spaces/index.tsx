import { router } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { usePendingReservations, useResources } from '../../../../../reservation/api';
import { maintenanceState } from '../../../../../reservation/codes';
import { openText } from '../../../../../reservation/hours';
import { monthDay } from '../../../../../reservation/seoul';
import { ListLoading, MenuRow } from '../../../../../ui/blocks';
import { ErrorState, Note, Section } from '../../../../../ui/kit';
import { space } from '../../../../../ui/tokens';

/** S-45 연습 공간 관리 */
export default function Spaces() {
  const { clubId, club, perms } = useManaged();
  const approver = perms.has('RESERVATION_APPROVE');
  const requests = usePendingReservations(clubId, approver).data?.items?.length ?? 0;
  const list = useResources(clubId);
  const spaces = list.data?.items ?? [];

  return (
    <ManageScreen title="연습실 관리" club={club} need="RESOURCE_MANAGE">
      {list.isPending ? (
        <ListLoading what="공간을" />
      ) : !list.data ? (
        <ErrorState message={messageOf(list.error)} onRetry={() => void list.refetch()} />
      ) : (
        <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.xl, paddingBottom: space.xxl }}>
          <View>
            {spaces.map((r, i) => (
              <MenuRow
                key={r.resourceId}
                last={i === spaces.length - 1}
                icon="place"
                title={r.name}
                sub={[
                  [r.capacity ? `정원 ${r.capacity}명` : null, r.approvalMode === 'AUTO' ? '바로 예약' : '승인 필요', r.maxHours ? `최대 ${r.maxHours}시간` : null, openText(r)].filter(Boolean).join(', '),
                  r.maintenance && `${r.maintenance.reason}, ${monthDay(r.maintenance.endsOn)}까지`,
                ]
                  .filter(Boolean)
                  .join('\n')}
                badge={r.maintenance && maintenanceState(r.maintenance)}
                onPress={() => router.push(`/clubs/${clubId}/manage/spaces/${r.resourceId}`)}
              />
            ))}
            {spaces.length ? null : <Note>연습실을 추가하면 부원이 예약할 수 있어요.</Note>}
          </View>
          <View>
            {spaces.length ? <Section title="예약과 공간" /> : null}
            {approver ? (
              <>
                <MenuRow icon="check" title="예약 승인 대기" badge={requests ? `${requests}건` : undefined} tone="strong" onPress={() => router.push(`/clubs/${clubId}/reservations/requests`)} />
                <MenuRow icon="schedule" title="정기 예약" onPress={() => router.push(`/clubs/${clubId}/reservations/recurring`)} />
              </>
            ) : null}
            <MenuRow last icon="plus" title="공간 추가하기" onPress={() => router.push(`/clubs/${clubId}/manage/spaces/new`)} />
          </View>
        </ScrollView>
      )}
    </ManageScreen>
  );
}
