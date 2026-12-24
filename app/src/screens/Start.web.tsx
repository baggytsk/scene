import { Redirect, useLocalSearchParams } from 'expo-router';
import { useEffect, useRef } from 'react';
import { takeReturn } from '../auth/returnTo';
import { useMe } from '../auth/session';
import { notifyWithdrawalCanceled } from '../auth/withdrawal';

/**
 * 웹의 첫 주소(/). 로그인하지 않아도 홈으로 간다.
 * 카카오 로그인은 서버가 여기로 돌려보내므로, 로그인 전에 보던 곳이 있으면 그리로 간다.
 */
export default function Start() {
  const me = useMe();
  const target = useRef<string | null>(null);
  const canceled = useLocalSearchParams<{ withdrawalCanceled?: string }>().withdrawalCanceled === '1' && !!me.data;
  useEffect(() => {
    if (canceled) {
      notifyWithdrawalCanceled();
    }
  }, [canceled]);
  if (me.isPending) {
    return (
      <div className="sw splash" role="status" aria-label="SCENE을 불러오고 있어요">
        <span className="logo">SCENE</span>
        <span className="spinner" />
      </div>
    );
  }
  target.current ??= (me.data ? takeReturn() : null) ?? '/home';
  return <Redirect href={target.current as '/home'} />;
}
