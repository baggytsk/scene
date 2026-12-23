import { router } from 'expo-router';
import { useState } from 'react';
import { FlatList, Pressable, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../club/manage';
import {
  useApproveReservation,
  usePendingReservations,
  useRejectReservation,
  useResources,
  type Reservation,
} from '../../../../reservation/api';
import { rangeLabel } from '../../../../reservation/seoul';
import { Button, Empty, ErrorText, Section, Text, confirm } from '../../../../ui/kit';
import { color, space, type } from '../../../../ui/tokens';

/** 예약 승인 대기 (시작 순). 승인하면 겹치는 다른 대기는 서버가 거절한다 */
export default function ReservationRequests() {
  const { clubId, club, perms } = useManaged();
  const approver = perms.has('RESERVATION_APPROVE');
  const list = usePendingReservations(clubId, approver);
  const resources = useResources(approver ? clubId : undefined);
  const approve = useApproveReservation(clubId);
  const reject = useRejectReservation(clubId);
  const [error, setError] = useState<string>();
  const nameOf = (id: string) => resources.data?.items?.find((r) => r.resourceId === id)?.name ?? '';

  const run = async (work: () => Promise<unknown>) => {
    setError(undefined);
    try {
      await work();
    } catch (e) {
      setError(messageOf(e));
    }
  };
  const doReject = async (r: Reservation) => {
    if (await confirm('예약을 거절할까요?', `${r.owner?.nickname ?? ''}, ${rangeLabel(r.startsAt, r.endsAt)}`, '거절')) {
      await run(() => reject.mutateAsync(r.reservationId));
    }
  };

  const renderItem = ({ item: r }: { item: Reservation }) => (
    <View style={{ paddingVertical: space.sm, gap: space.sm }}>
      <Pressable accessibilityRole="button" onPress={() => router.push(`/clubs/${clubId}/reservations/${r.reservationId}`)}>
        <Text style={type.rowTitle}>{`${nameOf(r.resourceId)}, ${rangeLabel(r.startsAt, r.endsAt)}`}</Text>
        <Text style={[type.rowSub, { color: color.sub }]}>
          {[`${r.owner?.nickname ?? ''} 신청`, r.participants.length ? `함께 ${r.participants.length}명` : null, r.memo].filter(Boolean).join(', ')}
        </Text>
      </Pressable>
      <View style={{ flexDirection: 'row', gap: 8 }}>
        <View style={{ flex: 1 }}>
          <Button
            small
            variant="secondary"
            label="거절"
            busy={reject.isPending && reject.variables === r.reservationId}
            onPress={() => doReject(r)}
          />
        </View>
        <View style={{ flex: 1 }}>
          <Button
            small
            label="승인"
            busy={approve.isPending && approve.variables === r.reservationId}
            onPress={() => run(() => approve.mutateAsync(r.reservationId))}
          />
        </View>
      </View>
    </View>
  );

  return (
    <ManageScreen title="예약 승인" club={club} need="RESERVATION_APPROVE">
      <ErrorText>{error ?? (list.error ? messageOf(list.error) : undefined)}</ErrorText>
      <FlatList
        ListHeaderComponent={<Section title={`승인 대기 ${list.data?.items?.length ?? 0}건`} />}
        ListFooterComponent={<Text style={[type.rowSub, { color: color.sub, paddingTop: space.md }]}>시작할 때까지 승인하지 않으면 저절로 거절돼요. 승인하면 같은 시간의 다른 대기는 거절돼요.</Text>}
        data={list.data?.items ?? []}
        keyExtractor={(r) => r.reservationId}
        renderItem={renderItem}
        ListEmptyComponent={list.isPending ? <Empty>불러오는 중…</Empty> : <Empty>기다리는 예약이 없어요</Empty>}
      />
    </ManageScreen>
  );
}
