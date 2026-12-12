import { useLocalSearchParams } from 'expo-router';
import { ScrollView, Text, View } from 'react-native';
import { ApiError, messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { myPermissions, useClub } from '../../../../club/api';
import { useCancelReservation, useLeaveReservation, useReservation } from '../../../../reservation/api';
import { END_REASONS, STATUSES } from '../../../../reservation/codes';
import { rangeLabel } from '../../../../reservation/seoul';
import { Button, Empty, ErrorText, Header, Loading, Screen, Sub, confirm } from '../../../../ui/kit';

/** 예약 상세. 알림을 눌러도 여기로 온다. 승인 · 거절 · 담당자 바꾸기 · 차단 지우기는 다음 묶음 */
export default function ReservationScreen() {
  const { clubId, reservationId } = useLocalSearchParams<{ clubId: string; reservationId: string }>();
  const me = useMe();
  const club = useClub(clubId);
  const detail = useReservation(clubId, reservationId);
  const cancel = useCancelReservation(clubId);
  const leave = useLeaveReservation(clubId);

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
  const error = cancel.error ?? leave.error;

  const doCancel = async () => {
    const extra = r.mine ? '' : ' 담당자와 함께하는 사람에게 알림이 가요.';
    if (await confirm('예약을 취소할까요?', `${rangeLabel(r.startsAt, r.endsAt)}${extra}`, '예약 취소')) {
      cancel.mutate(r.reservationId);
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
        {!block && open && (r.mine || approver) ? (
          <Button variant="plain" label="예약 취소" onPress={doCancel} busy={cancel.isPending} />
        ) : null}
        {!block && open && joined ? <Button variant="plain" label="함께하는 사람에서 빠지기" onPress={doLeave} busy={leave.isPending} /> : null}
      </ScrollView>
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
