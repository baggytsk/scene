import { router, useLocalSearchParams } from 'expo-router';
import { FlatList } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useTodayReservations } from '../../../../reservation/api';
import { dayLabel, rangeLabel, timeLabel, todaySeoul } from '../../../../reservation/seoul';
import { ListLoading } from '../../../../ui/blocks';
import { Empty, ErrorState, Header, Row, Screen, goBackOr } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';
import { Pull } from '../../../../ui/Pull';

/** 오늘 우리 동아리의 확정 예약 전부 (모든 공간, 시작 순). 부원 누구나 */
export default function TodayReservations() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const list = useTodayReservations(clubId);
  const day = `${dayLabel(todaySeoul())} `;
  // 오늘 시작한 것은 시각만, 어제부터 이어진 것은 날짜까지
  const when = (startsAt: string, endsAt: string) => {
    const range = rangeLabel(startsAt, endsAt);
    return range.startsWith(day) ? range.slice(day.length) : range;
  };
  return (
    <Screen>
      <Header title="오늘 전체 예약" onBack={() => goBackOr(`/clubs/${clubId}/reservations`)} />
      {list.isPending ? (
        <ListLoading what="예약을" />
      ) : !list.data ? (
        <ErrorState message={messageOf(list.error)} onRetry={() => void list.refetch()} />
      ) : (
        <FlatList
          data={list.data.items}
          keyExtractor={(r) => r.reservationId}
          renderItem={({ item: r }) => (
            <Row
              title={r.title || `${timeLabel(r.startsAt)} 예약`}
              sub={[when(r.startsAt, r.endsAt), r.resourceName, r.ownerNickname ?? '(탈퇴한 회원)'].join(', ')}
              onPress={() => router.push(`/clubs/${clubId}/reservations/${r.reservationId}`)}
            />
          )}
          ListEmptyComponent={<Empty title="오늘은 예약이 없어요">시간표에서 빈 시간을 골라 예약해 보세요.</Empty>}
          contentContainerStyle={{ paddingBottom: space.xxl }}
          refreshControl={<Pull onRefresh={() => list.refetch()} />}
        />
      )}
    </Screen>
  );
}
