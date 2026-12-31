import { useLocalSearchParams } from 'expo-router';
import { useState, type ComponentProps } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../../../api/errors';
import { myPermissions, useClub } from '../../../../../club/api';
import { useLoan, useReturnItem } from '../../../../../item/api';
import { LOAN_END_REASONS, LOAN_STATES, periodOf } from '../../../../../item/codes';
import { useApproveReservation, useCancelReservation, useDeleteRejectReason, useRejectReservation } from '../../../../../reservation/api';
import { RejectScreen } from '../../../../../reservation/RejectScreen';
import { personName } from '../../../../../reservation/codes';
import { label } from '../../../../../reservation/seoul';
import { KeyValue, MenuRow, Pair } from '../../../../../ui/blocks';
import { Badge, Button, Empty, ErrorState, ErrorText, Header, Loading, Note, Screen, Sub, Title, confirm } from '../../../../../ui/kit';
import { space } from '../../../../../ui/tokens';

/** 물품 예약 상세. 알림을 눌러도 여기로 온다. 빌린 사람은 취소 · 반납, 예약 승인 권한자는 승인 · 거절도 */
export default function LoanScreen() {
  const { clubId, reservationId } = useLocalSearchParams<{ clubId: string; reservationId: string }>();
  const club = useClub(clubId);
  const detail = useLoan(clubId, reservationId);
  const approve = useApproveReservation(clubId);
  const reject = useRejectReservation(clubId);
  const eraseReason = useDeleteRejectReason(clubId);
  const [rejecting, setRejecting] = useState(false);
  const cancel = useCancelReservation(clubId);
  const giveBack = useReturnItem(clubId);

  if (detail.isPending || club.isPending) return <Loading />;
  if (!detail.data) {
    const gone = detail.error instanceof ApiError && (detail.error.problem.status === 403 || detail.error.problem.status === 404);
    return (
      <Screen narrow>
        <Header title="물품 대여" />
        {gone ? <Empty title="볼 수 없는 예약이에요">동아리를 나갔거나 지워진 예약일 수 있어요.</Empty> : <ErrorState message={messageOf(detail.error)} onRetry={() => void detail.refetch()} />}
      </Screen>
    );
  }

  if (rejecting) {
    return <RejectScreen clubId={clubId} reservationId={reservationId} onClose={() => setRejecting(false)} onStale={() => void detail.refetch()} />;
  }

  const loan = detail.data;
  const approver = myPermissions(club.data).has('RESERVATION_APPROVE');
  const decide = approver && loan.state === 'PENDING';
  const cancelable = (loan.state === 'PENDING' || loan.state === 'RESERVED') && (loan.mine || approver);
  const returnable = (loan.state === 'OUT' || loan.state === 'OVERDUE') && (loan.mine || approver);
  const error = approve.error ?? reject.error ?? eraseReason.error ?? cancel.error ?? giveBack.error;
  const what = `${loan.itemName}, ${periodOf(loan)}`;
  // 그사이 상태가 바뀌어 실패했으면 지금 상태를 다시 읽는다
  const again = { onError: () => void detail.refetch() };

  const doReject = async () => {
    // 앞 서버는 사유를 모른다 (응답에 칸이 없다): 묻지 않고 거절만 한다
    if (loan.rejectReason !== undefined) return setRejecting(true);
    if (await confirm('대여 신청을 거절할까요?', what, '거절하기')) reject.mutate({ reservationId }, again);
  };
  const doErase = async () => {
    if (await confirm('거절 사유를 지울까요?', '신청자와 운영진 모두에게 보이지 않아요. 되돌릴 수 없어요.', '지우기', 'danger')) eraseReason.mutate(reservationId, again);
  };
  const doCancel = async () => {
    if (await confirm('대여 예약을 취소할까요?', loan.mine ? what : `${what}. 빌리는 사람에게 알림이 가요.`, '취소하기')) cancel.mutate(reservationId, again);
  };
  const doReturn = async () => {
    if (await confirm('반납할까요?', `${loan.itemName}. 반납하면 되돌릴 수 없고, 다른 부원이 바로 빌릴 수 있어요.`, '반납하기', 'primary')) giveBack.mutate(reservationId, again);
  };

  const actions: ComponentProps<typeof MenuRow>[] = [];
  if (approver && loan.rejectReason) actions.push({ icon: 'trash', title: '거절 사유 지우기', onPress: () => !eraseReason.isPending && void doErase() });
  if (decide && loan.mine) actions.push({ icon: 'close', title: '예약 취소하기', onPress: () => !cancel.isPending && void doCancel() });

  return (
    <Screen narrow
      footer={
        decide ? (
          <Pair
            left={<Button variant="secondary" label="거절하기" onPress={doReject} busy={reject.isPending} />}
            right={<Button label="승인하기" onPress={() => approve.mutate(reservationId, again)} busy={approve.isPending} />}
          />
        ) : returnable ? (
          <Button label="반납하기" onPress={doReturn} busy={giveBack.isPending} />
        ) : cancelable ? (
          <Button variant="secondary" label="예약 취소하기" onPress={doCancel} busy={cancel.isPending} />
        ) : undefined
      }
    >
      <Header title={decide ? '대여 신청 상세' : '물품 대여'} />
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <View style={{ gap: space.sm }}>
          <Title>{loan.itemName}</Title>
          <Sub>{periodOf(loan)}</Sub>
          <View style={{ alignItems: 'flex-start' }}>
            <Badge label={LOAN_STATES[loan.state]} tone={loan.state === 'OVERDUE' ? 'urgent' : loan.state === 'RESERVED' ? 'applied' : 'default'} />
          </View>
        </View>
        <View>
          {loan.endReason ? <KeyValue label="이유" value={LOAN_END_REASONS[loan.endReason]} /> : null}
          {loan.rejectReason ? <KeyValue label="거절 사유" value={loan.rejectReason} /> : null}
          <KeyValue label={decide ? '신청자' : '빌리는 사람'} value={loan.mine ? '나' : loan.borrower ? personName(loan.borrower) : ''} />
          {loan.returnedAt ? <KeyValue label="반납한 때" value={label(loan.returnedAt)} /> : null}
          {loan.memo ? <KeyValue label="목적" value={loan.memo} /> : null}
        </View>
        {decide ? <Note>승인하면 신청자에게 알림이 가요. 날짜가 겹치는 다른 신청은 거절돼요.</Note> : null}
        {returnable ? <Note>{loan.mine ? '물품을 돌려놓은 뒤 반납하기를 눌러 주세요. 안 가져갔어도 반납하기를 누르면 끝나요.' : '물품을 돌려받았으면 대신 반납 처리할 수 있어요.'}</Note> : null}
        <ErrorText>{error ? messageOf(error) : undefined}</ErrorText>
        <View>
          {actions.map((a, i) => (
            <MenuRow key={a.title} last={i === actions.length - 1} {...a} />
          ))}
        </View>
      </ScrollView>
    </Screen>
  );
}
