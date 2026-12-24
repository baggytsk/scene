import { router } from 'expo-router';
import { FlatList } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { useReturns, type ReturnState } from '../../../../reservation/api';
import { personName } from '../../../../reservation/codes';
import { rangeLabel } from '../../../../reservation/seoul';
import { ListLoading } from '../../../../ui/blocks';
import { Badge, Empty, ErrorState, Note, Row } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

const STATES: Record<ReturnState, string> = { MISSING: '기록 없음', WRITTEN: '확인 전', CONFIRMED: '확인함' };

/** 사용 후 기록 (늦게 끝난 순). 보기 · 확인은 예약 상세에서 */
export default function Returns() {
  const { clubId, club, perms } = useManaged();
  const list = useReturns(clubId, perms.has('RESERVATION_APPROVE'));
  const items = list.data?.items ?? [];

  return (
    <ManageScreen title="사용 후 기록" club={club} need="RESERVATION_APPROVE">
      {list.isPending ? (
        <ListLoading what="기록을" />
      ) : !list.data ? (
        <ErrorState message={messageOf(list.error)} onRetry={() => void list.refetch()} />
      ) : (
        <FlatList
          data={items}
          keyExtractor={(i) => i.reservation.reservationId}
          renderItem={({ item: { reservation: r, resourceName, state } }) => (
            <Row
              title={rangeLabel(r.startsAt, r.endsAt)}
              sub={[resourceName, r.owner && personName(r.owner), r.memo].filter(Boolean).join(', ')}
              right={<Badge label={STATES[state]} tone={state === 'WRITTEN' ? 'strong' : 'default'} />}
              onPress={() => router.push(`/clubs/${clubId}/reservations/${r.reservationId}`)}
            />
          )}
          ListEmptyComponent={<Empty title="아직 볼 기록이 없어요">연습실 설정에서 사용 후 기록 받기를 켜면 끝난 예약이 여기에 보여요.</Empty>}
          ListFooterComponent={items.length ? <Note>최근 7일에 끝난 예약과 아직 확인하지 않은 기록이 보여요.</Note> : undefined}
          contentContainerStyle={{ paddingBottom: space.xxl }}
          refreshing={list.isRefetching}
          onRefresh={() => void list.refetch()}
        />
      )}
    </ManageScreen>
  );
}
