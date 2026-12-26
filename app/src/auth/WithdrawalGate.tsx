import { useState, type ReactElement } from 'react';
import { Modal, View } from 'react-native';
import { messageOf } from '../api/errors';
import { Button, ErrorState, ErrorText, Loading, Screen, Text } from '../ui/kit';
import { color, space, type } from '../ui/tokens';
import { useMe, useMemberKnown } from './session';
import { signOut } from './signOut';
import { useCancelWithdrawal, withdrawalDay } from './withdrawal';

/**
 * 쌓인 화면마다 감싼다. 탈퇴 대기 회원이면 그리지 않는다: 덮기만 하면 뒤에서 막힌 조회가 계속 나간다.
 * 링크로 바로 들어온 화면은 누구인지 알 때까지 기다린다 (처음 한 번만).
 * 읽지 못하면 다시 해 보게 한다: 대기 회원일 수도 있어 그리지 않는다. 시작 화면은 같은 것을 스스로 한다
 */
export function MemberScreen({ start, children }: { start: boolean; children: ReactElement }) {
  const me = useMe();
  const known = useMemberKnown();
  if (start) return children;
  if (!known) return me.isError ? <MemberError me={me} /> : <Loading />;
  return me.data?.status === 'WITHDRAWAL_PENDING' ? <View style={{ flex: 1 }} /> : children;
}

/** 누구인지 읽지 못했을 때. 여기서 useMe를 부르면 뜰 때마다 다시 읽어 끝나지 않으므로 받아서 쓴다 */
export function MemberError({ me }: { me: ReturnType<typeof useMe> }) {
  return (
    <Screen>
      <ErrorState message={messageOf(me.error)} onRetry={() => me.refetch()} />
    </Screen>
  );
}

/** 탈퇴를 신청한 회원이 로그인하면 앱 전체를 덮는다. 링크로 들어온 화면도 막아야 해서 탭이 아니라 루트에 둔다 */
export function WithdrawalGate() {
  const me = useMe().data;
  const cancel = useCancelWithdrawal();
  const [leaving, setLeaving] = useState(false);
  if (me?.status !== 'WITHDRAWAL_PENDING') return null;
  const leave = async () => {
    setLeaving(true);
    await signOut();
    setLeaving(false);
  };
  return (
    <Modal visible animationType="none" onRequestClose={() => undefined}>
      <View style={{ flex: 1, justifyContent: 'center', padding: space.xxl, backgroundColor: color.bg }}>
        <View style={{ width: '100%', maxWidth: 440, alignSelf: 'center', gap: space.xxl }}>
          <View style={{ gap: space.sm }}>
            <Text accessibilityRole="header" style={type.sheetTitle}>
              탈퇴를 신청한 계정이에요
            </Text>
            <Text style={[type.prose, { color: color.sub }]}>
              {(me.withdrawalCompletesAt ? `${withdrawalDay(me.withdrawalCompletesAt)}에 정보가 지워져요. ` : '') +
                '취소하면 계속 쓸 수 있어요. 이미 취소된 예약과 행사 신청은 돌아오지 않아요.'}
            </Text>
          </View>
          <View style={{ gap: space.sm }}>
            <ErrorText>{cancel.isError ? messageOf(cancel.error) : undefined}</ErrorText>
            <Button label="탈퇴 취소하기" onPress={() => cancel.mutate()} busy={cancel.isPending} disabled={leaving} />
            <Button variant="plain" label="로그아웃" onPress={leave} busy={leaving} disabled={cancel.isPending} />
          </View>
        </View>
      </View>
    </Modal>
  );
}
