import { Redirect } from 'expo-router';
import { useMe } from '../auth/session';
import { Loading } from '../ui/kit';

/** S-01 시작: 저장된 로그인으로 회원을 읽어 홈 또는 로그인으로 */
export default function Start() {
  const me = useMe();
  if (me.isPending) {
    return <Loading />;
  }
  return <Redirect href={me.data ? '/home' : '/login'} />;
}
