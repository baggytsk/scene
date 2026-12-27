import { router } from 'expo-router';
import { FlatList } from 'react-native';
import { messageOf } from '../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { useRecurrences } from '../../../../../reservation/api';
import { hoursLabel } from '../../../../../reservation/recurrence';
import { personName } from '../../../../../reservation/codes';
import { monthDay, weekdayName } from '../../../../../reservation/seoul';
import { Finished, ListLoading, MenuRow } from '../../../../../ui/blocks';
import { Button, ErrorState } from '../../../../../ui/kit';
import { space } from '../../../../../ui/tokens';

/** 정기 예약 목록 (끝나지 않은 것). 예약 승인 권한자만 */
export default function RecurringList() {
  const { clubId, club, perms } = useManaged();
  const list = useRecurrences(clubId, perms.has('RESERVATION_APPROVE'));

  const items = list.data?.items ?? [];
  const add = () => router.push(`/clubs/${clubId}/reservations/recurring/new`);

  return (
    <ManageScreen title="정기 예약" club={club} need="RESERVATION_APPROVE">
      {list.isPending ? (
        <ListLoading />
      ) : !list.data ? (
        <ErrorState message={messageOf(list.error)} onRetry={() => void list.refetch()} />
      ) : !items.length ? (
        <Finished icon="schedule" title="정기 예약이 없어요" action={<Button label="정기 예약 만들기" onPress={add} />}>
          매주 같은 요일과 시각에 최대 6개월까지 잡을 수 있어요.
        </Finished>
      ) : (
        <FlatList
          data={items}
          keyExtractor={(r) => r.recurrenceId}
          renderItem={({ item: r }) => (
            <MenuRow
              icon="schedule"
              title={r.name}
              sub={[r.resourceName, `매주 ${weekdayName(r.weekday)} ${hoursLabel(r.startHour, r.endHour)}`, `${monthDay(r.endsOn)}까지`, personName(r.owner)].filter(Boolean).join(', ')}
              onPress={() => router.push(`/clubs/${clubId}/reservations/recurring/${r.recurrenceId}`)}
            />
          )}
          ListFooterComponent={<MenuRow last icon="plus" title="정기 예약 만들기" onPress={add} />}
          contentContainerStyle={{ paddingBottom: space.xxl }}
        />
      )}
    </ManageScreen>
  );
}
