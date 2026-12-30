import { router } from 'expo-router';
import { FlatList, Pressable, View, useWindowDimensions } from 'react-native';
import { isWeb } from '../../../../../auth/tokens';
import { messageOf } from '../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { useRecurrences } from '../../../../../reservation/api';
import { hoursLabel } from '../../../../../reservation/recurrence';
import { personName } from '../../../../../reservation/codes';
import { monthDay, weekdayName } from '../../../../../reservation/seoul';
import { Finished, ListLoading, MenuRow } from '../../../../../ui/blocks';
import { Button, ErrorState, Text } from '../../../../../ui/kit';
import { color, space, type } from '../../../../../ui/tokens';

/** 정기 예약 목록 (끝나지 않은 것). 예약 승인 권한자만 */
export default function RecurringList() {
  const { clubId, club, perms } = useManaged();
  const list = useRecurrences(clubId, perms.has('RESERVATION_APPROVE'));

  const items = list.data?.items ?? [];
  const add = () => router.push(`/clubs/${clubId}/reservations/recurring/new`);
  const table = isWeb && useWindowDimensions().width > 1023;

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
          renderItem={({ item: r }) =>
            table ? (
              <Pressable accessibilityRole="button" accessibilityLabel={r.name} onPress={() => router.push(`/clubs/${clubId}/reservations/recurring/${r.recurrenceId}`)} style={({ pressed }) => [{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 56, paddingVertical: space.sm, borderBottomWidth: 1, borderBottomColor: color.line }, pressed && { opacity: 0.7 }]}>
                <Text style={[type.bodyStrong, { flex: 1.2, minWidth: 0 }]} numberOfLines={1}>{r.name}</Text>
                <Text style={[type.caption, { flex: 1, minWidth: 0, color: color.sub }]} numberOfLines={1}>{r.resourceName}</Text>
                <Text style={[type.caption, { flex: 1.2, minWidth: 0, color: color.sub }]} numberOfLines={1}>{`매주 ${weekdayName(r.weekday)} ${hoursLabel(r.startHour, r.endHour)}`}</Text>
                <Text style={[type.caption, { width: 110, color: color.sub }]} numberOfLines={1}>{`${monthDay(r.endsOn)}까지`}</Text>
                <Text style={[type.caption, { flex: 1, minWidth: 0, color: color.sub }]} numberOfLines={1}>{personName(r.owner)}</Text>
                <Text style={[type.captionStrong, { width: 64, textAlign: 'right', color: color.subStrong }]}>상세 보기</Text>
              </Pressable>
            ) : (
              <MenuRow
                icon="schedule"
                title={r.name}
                sub={[r.resourceName, `매주 ${weekdayName(r.weekday)} ${hoursLabel(r.startHour, r.endHour)}`, `${monthDay(r.endsOn)}까지`, personName(r.owner)].filter(Boolean).join(', ')}
                onPress={() => router.push(`/clubs/${clubId}/reservations/recurring/${r.recurrenceId}`)}
              />
            )
          }
          ListHeaderComponent={
            table ? (
              <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 40, borderBottomWidth: 1, borderBottomColor: color.lineStrong }}>
                <Text style={[type.captionStrong, { flex: 1.2, minWidth: 0, color: color.sub }]}>정기 예약</Text>
                <Text style={[type.captionStrong, { flex: 1, minWidth: 0, color: color.sub }]}>공간</Text>
                <Text style={[type.captionStrong, { flex: 1.2, minWidth: 0, color: color.sub }]}>요일, 시간</Text>
                <Text style={[type.captionStrong, { width: 110, color: color.sub }]}>종료일</Text>
                <Text style={[type.captionStrong, { flex: 1, minWidth: 0, color: color.sub }]}>담당자</Text>
                <Text style={[type.captionStrong, { width: 64, textAlign: 'right', color: color.sub }]}>상세</Text>
              </View>
            ) : undefined
          }
          ListFooterComponent={<MenuRow last icon="plus" title="정기 예약 만들기" onPress={add} />}
          contentContainerStyle={{ paddingBottom: space.xxl }}
        />
      )}
    </ManageScreen>
  );
}
