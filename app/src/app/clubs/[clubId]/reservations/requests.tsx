import { router } from 'expo-router';
import { FlatList, Pressable, View, useWindowDimensions } from 'react-native';
import { isWeb } from '../../../../auth/tokens';
import { messageOf } from '../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { usePendingReservations, useRecentDecisions, useResources } from '../../../../reservation/api';
import { personName } from '../../../../reservation/codes';
import { monthDay, rangeLabel, seoulDate } from '../../../../reservation/seoul';
import { Finished, ListLoading } from '../../../../ui/blocks';
import { Badge, Button, ErrorState, Note, Row, Section, Text } from '../../../../ui/kit';
import { color, space, type } from '../../../../ui/tokens';
import { Pull } from '../../../../ui/Pull';

/** S-48 예약 승인 대기 (시작 순). 승인 · 거절은 예약 상세에서. 승인하면 겹치는 다른 대기는 서버가 거절한다 */
export default function ReservationRequests() {
  const { clubId, club, perms } = useManaged();
  const approver = perms.has('RESERVATION_APPROVE');
  const list = usePendingReservations(clubId, approver);
  const resources = useResources(approver ? clubId : undefined);
  const recent = useRecentDecisions(clubId, approver).data?.items ?? [];
  const nameOf = (id: string) => resources.data?.items?.find((r) => r.resourceId === id)?.name;
  const items = list.data?.items ?? [];
  const table = isWeb && useWindowDimensions().width > 1023;

  return (
    <ManageScreen title="예약 승인" club={club} need="RESERVATION_APPROVE">
      {list.isPending ? (
        <ListLoading what="예약을" />
      ) : !list.data ? (
        <ErrorState message={messageOf(list.error)} onRetry={() => void list.refetch()} />
      ) : (
        <FlatList
          data={items}
          keyExtractor={(r) => r.reservationId}
          renderItem={({ item: r }) =>
            table ? (
              <Pressable accessibilityRole="button" accessibilityLabel={`${nameOf(r.resourceId) ?? '예약 신청'}, ${rangeLabel(r.startsAt, r.endsAt)}`} onPress={() => router.push(`/clubs/${clubId}/reservations/${r.reservationId}`)} style={({ pressed }) => [{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 56, paddingVertical: space.sm, borderBottomWidth: 1, borderBottomColor: color.line }, pressed && { opacity: 0.7 }]}>
                <Text style={[type.bodyStrong, { flex: 1.2, minWidth: 0 }]} numberOfLines={1}>{[nameOf(r.resourceId), r.memo].filter(Boolean).join(', ') || '예약 신청'}</Text>
                <Text style={[type.caption, { flex: 1.4, minWidth: 0, color: color.sub }]} numberOfLines={2}>{rangeLabel(r.startsAt, r.endsAt)}</Text>
                <Text style={[type.caption, { flex: 1, minWidth: 0, color: color.sub }]} numberOfLines={1}>{r.owner ? personName(r.owner) : ''}</Text>
                <Text style={[type.caption, { width: 72, textAlign: 'right', color: color.sub }]}>{r.participants.length ? `함께 ${r.participants.length}명` : ''}</Text>
                <Text style={[type.captionStrong, { width: 64, textAlign: 'right', color: color.subStrong }]}>상세 보기</Text>
              </Pressable>
            ) : (
              <Row
                lines={2}
                subLines={3}
                title={[nameOf(r.resourceId), r.memo].filter(Boolean).join(', ') || '예약 신청'}
                sub={[rangeLabel(r.startsAt, r.endsAt), r.owner && personName(r.owner), r.participants.length ? `함께 ${r.participants.length}명` : undefined].filter(Boolean).join(', ')}
                onPress={() => router.push(`/clubs/${clubId}/reservations/${r.reservationId}`)}
              />
            )
          }
          ListHeaderComponent={
            items.length ? (
              <View>
                <Section title={`승인 대기 ${items.length}건`} />
                {table ? (
                  <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 40, borderBottomWidth: 1, borderBottomColor: color.lineStrong }}>
                    <Text style={[type.captionStrong, { flex: 1.2, minWidth: 0, color: color.sub }]}>공간, 제목</Text>
                    <Text style={[type.captionStrong, { flex: 1.4, minWidth: 0, color: color.sub }]}>시간</Text>
                    <Text style={[type.captionStrong, { flex: 1, minWidth: 0, color: color.sub }]}>신청자</Text>
                    <Text style={[type.captionStrong, { width: 72, textAlign: 'right', color: color.sub }]}>함께 쓰는 사람</Text>
                    <Text style={[type.captionStrong, { width: 64, textAlign: 'right', color: color.sub }]}>상세</Text>
                  </View>
                ) : null}
              </View>
            ) : undefined
          }
          ListEmptyComponent={<Finished icon="schedule" title="승인 대기 중인 예약이 없어요" action={<Button variant="secondary" label="동아리 관리로 돌아가기" onPress={() => router.dismissTo(`/clubs/${clubId}/manage`)} />} />}
          ListFooterComponent={
            <View style={{ gap: space.lg }}>
              {items.length ? <Note>시작할 때까지 승인하지 않으면 저절로 거절돼요.</Note> : null}
              {recent.length ? (
                <View>
                  <Section title="최근 처리" />
                  {recent.map(({ reservation: r, resourceName, decidedAt }) => {
                    const ok = r.status === 'CONFIRMED';
                    return (
                      <Row
                        key={r.reservationId}
                        title={resourceName}
                        subLines={3}
                        sub={[rangeLabel(r.startsAt, r.endsAt), r.owner && personName(r.owner), decidedAt && `${monthDay(seoulDate(decidedAt))} ${ok ? '승인' : '거절'}`, r.rejectReason].filter(Boolean).join(', ')}
                        right={<Badge label={ok ? '승인됨' : '거절됨'} tone={ok ? 'strong' : 'default'} />}
                        onPress={() => router.push(`/clubs/${clubId}/reservations/${r.reservationId}`)}
                      />
                    );
                  })}
                  <Note>최근 7일에 처리한 신청이에요.</Note>
                </View>
              ) : null}
            </View>
          }
          contentContainerStyle={{ paddingBottom: space.xxl }}
          refreshControl={<Pull onRefresh={() => list.refetch()} />}
        />
      )}
    </ManageScreen>
  );
}
