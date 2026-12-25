import { useLocalSearchParams } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../../../api/errors';
import { myPermissions, useClub } from '../../../../../club/api';
import { useLoan, useReturnItem } from '../../../../../item/api';
import { LOAN_END_REASONS, LOAN_STATES, periodOf } from '../../../../../item/codes';
import { useApproveReservation, useCancelReservation, useRejectReservation } from '../../../../../reservation/api';
import { personName } from '../../../../../reservation/codes';
import { label } from '../../../../../reservation/seoul';
import { Button, Empty, ErrorState, ErrorText, Header, InfoRow, Loading, Note, Screen, Sub, Title, confirm } from '../../../../../ui/kit';
import { space } from '../../../../../ui/tokens';

/** 물품 예약 상세. 알림을 눌러도 여기로 온다. 빌린 사람은 취소 · 반납, 예약 승인 권한자는 승인 · 거절도 */
export default function LoanScreen() {
  const { clubId, reservationId } = useLocalSearchParams<{ clubId: string; reservationId: string }>();
  const club = useClub(clubId);
  const detail = useLoan(clubId, reservationId);
  const approve = useApproveReservation(clubId);
  const reject = useRejectReservation(clubId);
  const cancel = useCancelReservation(clubId);
  const giveBack = useReturnItem(clubId);

  if (detail.isPending || club.isPending) return <Loading />;
  if (!detail.data) {
    const gone = detail.error instanceof ApiError && (detail.error.problem.status === 403 || detail.error.problem.status === 404);
    return (
      <Screen>
        <Header title="물품 대여" />
        {gone ? <Empty title="볼 수 없는 예약이에요">동아리를 나갔거나 지워진 예약일 수 있어요.</Empty> : <ErrorState message={messageOf(detail.error)} onRetry={() => void detail.refetch()} />}
      </Screen>
    );
  }

  const loan = detail.data;
  const approver = myPermissions(club.data).has('RESERVATION_APPROVE');
  const decide = approver && loan.state === 'PENDING';
  const cancelable = (loan.state === 'PENDING' || loan.state === 'RESERVED') && (loan.mine || approver);
  const returnable = (loan.state === 'OUT' || loan.state === 'OVERDUE') && (loan.mine || approver);
  const error = approve.error ?? reject.error ?? cancel.error ?? giveBack.error;
  const what = `${loan.itemName}, ${periodOf(loan)}`;
  // 그사이 상태가 바뀌어 실패했으면 지금 상태를 다시 읽는다
  const again = { onError: () => void detail.refetch() };

  const doReject = async () => {
    if (await confirm('대여 신청을 거절할까요?', what, '거절하기')) reject.mutate(reservationId, again);
  };
  const doCancel = async () => {
    if (await confirm('대여 예약을 취소할까요?', loan.mine ? what : `${what}. 빌리는 사람에게 알림이 가요.`, '취소하기')) cancel.mutate(reservationId, again);
  };
  const doReturn = async () => {
    if (await confirm('반납할까요?', `${loan.itemName}. 반납하면 되돌릴 수 없고, 다른 부원이 바로 빌릴 수 있어요.`, '반납하기', 'primary')) giveBack.mutate(reservationId, again);
  };

  return (
    <Screen
      footer={
        decide ? (
          <>
            <Button variant="plain" label="거절하기" onPress={doReject} busy={reject.isPending} />
            <Button label="승인하기" onPress={() => approve.mutate(reservationId, again)} busy={approve.isPending} />
          </>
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
        </View>
        <View>
          <InfoRow label="상태" value={LOAN_STATES[loan.state]} />
          {loan.endReason ? <InfoRow label="이유" value={LOAN_END_REASONS[loan.endReason]} /> : null}
          <InfoRow label={decide ? '신청자' : '빌리는 사람'} value={loan.mine ? '나' : loan.borrower ? personName(loan.borrower) : ''} />
          {loan.returnedAt ? <InfoRow label="반납한 때" value={label(loan.returnedAt)} /> : null}
          {loan.memo ? <InfoRow label="목적" value={loan.memo} /> : null}
        </View>
        {decide ? <Note>승인하면 신청자에게 알림이 가요. 날짜가 겹치는 다른 신청은 거절돼요.</Note> : null}
        {returnable ? <Note>{loan.mine ? '물품을 돌려놓은 뒤 반납하기를 눌러 주세요. 안 가져갔어도 반납하기를 누르면 끝나요.' : '물품을 돌려받았으면 대신 반납 처리할 수 있어요.'}</Note> : null}
        <ErrorText>{error ? messageOf(error) : undefined}</ErrorText>
        {decide && loan.mine ? <InfoRow label="예약 취소" onPress={() => !cancel.isPending && void doCancel()} /> : null}
      </ScrollView>
    </Screen>
  );
}
