import { router } from 'expo-router';
import { FlatList } from 'react-native';
import { messageOf } from '../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { useRecurrences } from '../../../../../reservation/api';
import { hoursLabel } from '../../../../../reservation/recurrence';
import { dayLabel, weekdayName } from '../../../../../reservation/seoul';
import { Button, Empty, ErrorText, Row, Sub } from '../../../../../ui/kit';

/** 정기 예약 목록 (끝나지 않은 것). 예약 승인 권한자만 */
export default function RecurringList() {
  const { clubId, club, perms } = useManaged();
  const list = useRecurrences(clubId, perms.has('RESERVATION_APPROVE'));

  return (
    <ManageScreen title="정기 예약" club={club} need="RESERVATION_APPROVE">
      <Button label="정기 예약 만들기" onPress={() => router.push(`/clubs/${clubId}/reservations/recurring/new`)} />
      <Sub>만들면 바로 확정돼요. 매주 같은 요일 · 시각, 최대 6개월</Sub>
      <ErrorText>{list.error ? messageOf(list.error) : undefined}</ErrorText>
      <FlatList
        data={list.data?.items ?? []}
        keyExtractor={(r) => r.recurrenceId}
        renderItem={({ item: r }) => (
          <Row
            title={`${r.name} · ${r.resourceName}`}
            sub={`매주 ${weekdayName(r.weekday)} ${hoursLabel(r.startHour, r.endHour)} · ${dayLabel(r.endsOn)}까지 · ${r.owner.nickname ?? ''}`}
            onPress={() => router.push(`/clubs/${clubId}/reservations/recurring/${r.recurrenceId}`)}
          />
        )}
        ListEmptyComponent={list.isPending ? <Empty>불러오는 중…</Empty> : <Empty>정기 예약이 없어요</Empty>}
      />
    </ManageScreen>
  );
}
