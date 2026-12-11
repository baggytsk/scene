import { Redirect } from 'expo-router';
import { useRef } from 'react';
import { takeReturn } from '../auth/returnTo';
import { useMe } from '../auth/session';
import { Loading } from '../ui/kit';

/**
 * S-01 시작: 저장된 로그인으로 회원을 읽어 홈 또는 로그인으로.
 * 웹 카카오 로그인은 서버가 여기(/)로 돌려보내므로, 로그인 전에 보던 곳이 있으면 그리로 간다.
 */
export default function Start() {
  const me = useMe();
  const target = useRef<string | null>(null);
  if (me.isPending) {
    return <Loading />;
  }
  if (!me.data) {
    return <Redirect href="/login" />;
  }
  target.current ??= takeReturn() ?? '/home';
  return <Redirect href={target.current as '/home'} />;
}
