import { Redirect } from 'expo-router';
import { useRef } from 'react';
import { takeReturn } from '../auth/returnTo';
import { useMe, useMemberKnown } from '../auth/session';
import { MemberError } from '../auth/WithdrawalGate';

/**
 * 웹의 첫 주소(/). 로그인하지 않아도 홈으로 간다.
 * 카카오 로그인은 서버가 여기로 돌려보내므로, 로그인 전에 보던 곳이 있으면 그리로 간다.
 */
export default function Start() {
  const me = useMe();
  const known = useMemberKnown();
  const target = useRef<string | null>(null);
  if (me.isPending) {
    return (
      <div className="sw splash" role="status" aria-label="SCENE을 불러오고 있어요">
        <span className="logo">SCENE</span>
        <span className="spinner" />
      </div>
    );
  }
  if (!known && me.isError) {
    // 누구인지 못 읽었다. 로그인하지 않은 것으로 치지 않고, 돌아갈 곳도 지우지 않고 다시 읽는다
    return <MemberError me={me} />;
  }
  target.current ??= (me.data ? takeReturn(me.data) : null) ?? '/home';
  return <Redirect href={target.current as '/home'} />;
}
