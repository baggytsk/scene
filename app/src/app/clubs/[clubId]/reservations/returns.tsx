import { router } from 'expo-router';
import { FlatList } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { useReturns, type ReturnState } from '../../../../reservation/api';
import { personName } from '../../../../reservation/codes';
import { rangeLabel } from '../../../../reservation/seoul';
import { ListLoading } from '../../../../ui/blocks';
import { Badge, Empty, ErrorState, Note, Row } from '../../../../ui/kit';
import { TableHead, TableRow, useWebOver } from '../../../../ui/table';
import { space } from '../../../../ui/tokens';
import { Pull } from '../../../../ui/Pull';

const COLUMNS = [{ label: '시간', flex: 1.6 }, { label: '연습실' }, { label: '예약자' }, { label: '목적' }, { label: '상태', width: 80 }];
const STATES: Record<ReturnState, string> = { MISSING: '기록 없음', WRITTEN: '확인 전', CONFIRMED: '확인함' };

/** 사용 후 기록 (늦게 끝난 순). 보기 · 확인은 예약 상세에서 */
export default function Returns() {
  const { clubId, club, perms } = useManaged();
  const list = useReturns(clubId, perms.has('RESERVATION_APPROVE'));
  const items = list.data?.items ?? [];
  const table = useWebOver();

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
          ListHeaderComponent={table && items.length ? <TableHead columns={COLUMNS} /> : undefined}
          renderItem={({ item: { reservation: r, resourceName, state } }) => {
            const time = rangeLabel(r.startsAt, r.endsAt);
            const badge = <Badge label={STATES[state]} tone={state === 'WRITTEN' ? 'strong' : 'default'} />;
            const open = () => router.push(`/clubs/${clubId}/reservations/${r.reservationId}`);
            return table ? (
              <TableRow columns={COLUMNS} name={`${time}, ${resourceName}, ${STATES[state]}`} onPress={open} cells={[time, resourceName, r.owner ? personName(r.owner) : '', r.memo ?? '', badge]} />
            ) : (
              <Row title={time} sub={[resourceName, r.owner && personName(r.owner), r.memo].filter(Boolean).join(', ')} right={badge} onPress={open} />
            );
          }}
          ListEmptyComponent={<Empty title="아직 볼 기록이 없어요">연습실 설정에서 사용 후 기록 받기를 켜면 끝난 예약이 여기에 보여요.</Empty>}
          ListFooterComponent={items.length ? <Note>최근 7일에 끝난 예약과 아직 확인하지 않은 기록이 보여요.</Note> : undefined}
          contentContainerStyle={{ paddingBottom: space.xxl }}
          refreshControl={<Pull onRefresh={() => list.refetch()} />}
        />
      )}
    </ManageScreen>
  );
}
