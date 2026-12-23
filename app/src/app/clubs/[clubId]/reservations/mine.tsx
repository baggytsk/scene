import { Redirect, router, useLocalSearchParams } from 'expo-router';
import { FlatList } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { useMyReservations } from '../../../../reservation/api';
import { STATUSES } from '../../../../reservation/codes';
import { rangeLabel } from '../../../../reservation/seoul';
import { ListLoading } from '../../../../ui/blocks';
import { Badge, Button, Empty, ErrorState, Header, Loading, Note, Row, Screen, goBackOr } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

/** S-35C 이 동아리의 내 예약 (다가오는 것) */
export default function MyReservations() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const me = useMe();
  const mine = useMyReservations(!!me.data);
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  const items = (mine.data?.items ?? []).filter((u) => u.club.clubId === clubId);
  const back = () => goBackOr(`/clubs/${clubId}/reservations`);
  return (
    <Screen>
      <Header title="내 예약" onBack={back} />
      {mine.isPending ? (
        <ListLoading what="예약을" />
      ) : !mine.data ? (
        <ErrorState message={messageOf(mine.error)} onRetry={() => void mine.refetch()} />
      ) : (
        <FlatList
          data={items}
          keyExtractor={(u) => u.reservation.reservationId}
          renderItem={({ item: { reservation: r, resourceName } }) => (
            <Row
              title={[resourceName, r.memo].filter(Boolean).join(', ')}
              sub={rangeLabel(r.startsAt, r.endsAt)}
              right={r.status === 'CONFIRMED' ? <Badge label="예약 확정" tone="strong" /> : <Badge label={STATUSES[r.status]} />}
              onPress={() => router.push(`/clubs/${clubId}/reservations/${r.reservationId}`)}
            />
          )}
          ListEmptyComponent={
            <Empty title="다가오는 예약이 없어요" action={<Button label="연습실 예약하기" onPress={back} />}>
              시간표에서 빈 시간을 골라 보세요.
            </Empty>
          }
          ListFooterComponent={items.length ? <Note>예약을 누르면 취소할 수 있어요.</Note> : undefined}
          contentContainerStyle={{ paddingBottom: space.xxl }}
          refreshing={mine.isRefetching}
          onRefresh={() => void mine.refetch()}
        />
      )}
    </Screen>
  );
}
