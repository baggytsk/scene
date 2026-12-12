import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, Text, View } from 'react-native';
import { ApiError, messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { myPermissions, useClub } from '../../../../club/api';
import {
  useApproveReservation,
  useCancelReservation,
  useChangeReservationOwner,
  useDeleteBlock,
  useLeaveReservation,
  useRejectReservation,
  useReservation,
} from '../../../../reservation/api';
import { MemberPicker } from '../../../../reservation/MemberPicker';
import { END_REASONS, STATUSES } from '../../../../reservation/codes';
import { rangeLabel } from '../../../../reservation/seoul';
import { Button, Empty, ErrorText, Header, Loading, Screen, Sub, confirm } from '../../../../ui/kit';

/** 예약 상세. 알림을 눌러도 여기로 온다. 예약 승인 권한자는 승인 · 거절 · 담당자 바꾸기 · 차단 지우기 */
export default function ReservationScreen() {
  const { clubId, reservationId } = useLocalSearchParams<{ clubId: string; reservationId: string }>();
  const me = useMe();
  const club = useClub(clubId);
  const detail = useReservation(clubId, reservationId);
  const cancel = useCancelReservation(clubId);
  const leave = useLeaveReservation(clubId);
  const approve = useApproveReservation(clubId);
  const reject = useRejectReservation(clubId);
  const changeOwner = useChangeReservationOwner(clubId);
  const unblock = useDeleteBlock(clubId);
  const [pickingOwner, setPickingOwner] = useState(false);

  if (detail.isPending || club.isPending || me.isPending) return <Loading />;

  const gone =
    detail.error instanceof ApiError && (detail.error.problem.status === 403 || detail.error.problem.status === 404);
  if (!detail.data) {
    return (
      <Screen>
        <Header title="예약" />
        {gone ? <Empty>볼 수 없어요. 동아리를 나갔거나 지워진 예약일 수 있어요</Empty> : <ErrorText>{messageOf(detail.error)}</ErrorText>}
      </Screen>
    );
  }

  const { reservation: r, resourceName } = detail.data;
  const block = r.kind === 'BLOCK';
  const open = (r.status === 'PENDING' || r.status === 'CONFIRMED') && Date.parse(r.startsAt) > Date.now();
  const approver = myPermissions(club.data).has('RESERVATION_APPROVE');
  const myId = me.data?.publicId;
  const joined = !!myId && (r.participants ?? []).some((p) => p.userId === myId);
  const error = cancel.error ?? leave.error ?? approve.error ?? reject.error ?? changeOwner.error ?? unblock.error;
  const blockLive = block && r.status === 'CONFIRMED' && Date.parse(r.endsAt) > Date.now();

  const doCancel = async () => {
    const extra = r.mine ? '' : ' 담당자와 함께하는 사람에게 알림이 가요.';
    if (await confirm('예약을 취소할까요?', `${rangeLabel(r.startsAt, r.endsAt)}${extra}`, '예약 취소')) {
      cancel.mutate(r.reservationId);
    }
  };
  const doReject = async () => {
    if (await confirm('예약을 거절할까요?', rangeLabel(r.startsAt, r.endsAt), '거절')) {
      reject.mutate(r.reservationId);
    }
  };
  const doUnblock = async () => {
    if (await confirm('막힌 시간을 풀까요?', rangeLabel(r.startsAt, r.endsAt), '풀기')) {
      unblock.mutate({ resourceId: r.resourceId, reservationId: r.reservationId }, { onSuccess: () => router.back() });
    }
  };
  const doLeave = async () => {
    if (await confirm('함께하는 사람에서 빠질까요?', rangeLabel(r.startsAt, r.endsAt), '빠지기')) {
      leave.mutate(r.reservationId);
    }
  };

  return (
    <Screen>
      <Header title={block ? '막힌 시간' : '예약'} />
      <ScrollView contentContainerStyle={{ gap: 14, paddingBottom: 24 }}>
        <View style={{ gap: 4 }}>
          <Text style={{ fontSize: 18, fontWeight: '700' }}>{resourceName}</Text>
          <Sub>{rangeLabel(r.startsAt, r.endsAt)}</Sub>
          <Sub>서울 시각</Sub>
        </View>
        <Line label="상태" value={`${block ? '막힘' : STATUSES[r.status]}${r.recurrenceId ? ' · 정기 예약 회차' : ''}`} />
        {r.endReason ? <Line label="이유" value={END_REASONS[r.endReason]} /> : null}
        {!block ? <Line label="담당자" value={r.mine ? '나' : (r.owner?.nickname ?? '')} /> : null}
        {(r.participants ?? []).length ? (
          <Line label="함께하는 사람" value={(r.participants ?? []).map((p) => (p.userId === myId ? '나' : p.nickname)).join(', ')} />
        ) : null}
        {r.memo ? <Line label={block ? '사유' : '목적'} value={r.memo} /> : null}
        {r.recurrenceId && open ? <Sub>취소하면 이 회차만 취소돼요</Sub> : null}
        <ErrorText>{error ? messageOf(error) : undefined}</ErrorText>
        {approver && open && r.status === 'PENDING' && !block ? (
          <View style={{ flexDirection: 'row', gap: 8 }}>
            <View style={{ flex: 1 }}>
              <Button variant="plain" label="거절" onPress={doReject} busy={reject.isPending} />
            </View>
            <View style={{ flex: 1 }}>
              <Button label="승인" onPress={() => approve.mutate(r.reservationId)} busy={approve.isPending} />
            </View>
          </View>
        ) : null}
        {approver && open && !block ? (
          <Button variant="plain" label="담당자 바꾸기" onPress={() => setPickingOwner(true)} busy={changeOwner.isPending} />
        ) : null}
        {approver && r.recurrenceId ? (
          <Button variant="plain" label="정기 예약 전체 보기" onPress={() => router.push(`/clubs/${clubId}/reservations/recurring/${r.recurrenceId}`)} />
        ) : null}
        {approver && blockLive ? <Button variant="plain" label="막힌 시간 풀기" onPress={doUnblock} busy={unblock.isPending} /> : null}
        {!block && open && (r.mine || approver) ? (
          <Button variant="plain" label="예약 취소" onPress={doCancel} busy={cancel.isPending} />
        ) : null}
        {!block && open && joined ? <Button variant="plain" label="함께하는 사람에서 빠지기" onPress={doLeave} busy={leave.isPending} /> : null}
      </ScrollView>
      <MemberPicker
        clubId={clubId}
        visible={pickingOwner}
        title="새 담당자"
        multiple={false}
        exclude={r.owner ? [r.owner.userId] : []}
        initial={[]}
        onDone={([picked]) => {
          setPickingOwner(false);
          changeOwner.mutate({ reservationId: r.reservationId, userId: picked.userId });
        }}
        onClose={() => setPickingOwner(false)}
      />
    </Screen>
  );
}

function Line({ label, value }: { label: string; value: string }) {
  return (
    <View style={{ gap: 2 }}>
      <Sub>{label}</Sub>
      <Text style={{ fontSize: 16 }}>{value}</Text>
    </View>
  );
}
