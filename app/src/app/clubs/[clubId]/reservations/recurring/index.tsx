import { router } from 'expo-router';
import { FlatList } from 'react-native';
import { messageOf } from '../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { useRecurrences } from '../../../../../reservation/api';
import { hoursLabel } from '../../../../../reservation/recurrence';
import { personName } from '../../../../../reservation/codes';
import { monthDay, weekdayName } from '../../../../../reservation/seoul';
import { ListLoading } from '../../../../../ui/blocks';
import { Empty, ErrorText, FAB_SPACE, FloatingButton, Row } from '../../../../../ui/kit';

/** 정기 예약 목록 (끝나지 않은 것). 예약 승인 권한자만 */
export default function RecurringList() {
  const { clubId, club, perms } = useManaged();
  const list = useRecurrences(clubId, perms.has('RESERVATION_APPROVE'));

  return (
    <ManageScreen title="정기 예약" club={club} need="RESERVATION_APPROVE">
      <ErrorText>{list.error ? messageOf(list.error) : undefined}</ErrorText>
      <FlatList
        data={list.data?.items ?? []}
        keyExtractor={(r) => r.recurrenceId}
        renderItem={({ item: r }) => (
          <Row
            title={r.name}
            sub={[r.resourceName, `매주 ${weekdayName(r.weekday)} ${hoursLabel(r.startHour, r.endHour)}`, `${monthDay(r.endsOn)}까지`, personName(r.owner)].filter(Boolean).join(', ')}
            onPress={() => router.push(`/clubs/${clubId}/reservations/recurring/${r.recurrenceId}`)}
          />
        )}
        ListEmptyComponent={list.isPending ? <ListLoading /> : <Empty title="정기 예약이 없어요">매주 같은 요일과 시각에 최대 6개월까지 잡을 수 있어요.</Empty>}
        contentContainerStyle={{ paddingBottom: FAB_SPACE }}
      />
      <FloatingButton label="정기 예약 만들기" onPress={() => router.push(`/clubs/${clubId}/reservations/recurring/new`)} />
    </ManageScreen>
  );
}
