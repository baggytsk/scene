import { Redirect } from 'expo-router';
import { useRef } from 'react';
import { Image, StyleSheet, View } from 'react-native';
import { takeReturn } from '../auth/returnTo';
import { useMe, useMemberKnown } from '../auth/session';
import { MemberError } from '../auth/WithdrawalGate';
import { color, size } from '../ui/tokens';
import { useLightStatusBar } from '../ui/useLightStatusBar';

/**
 * S-01 시작: 저장된 로그인으로 회원을 읽어 홈 또는 로그인으로.
 * 웹 카카오 로그인은 서버가 여기(/)로 돌려보내므로, 로그인 전에 보던 곳이 있으면 그리로 간다.
 */
export default function Start() {
  const me = useMe();
  const known = useMemberKnown();
  const target = useRef<string | null>(null);
  if (me.isPending) {
    return <Splash />;
  }
  if (!known && me.isError) {
    // 누구인지 못 읽었다. 로그인하지 않은 것으로 치지 않고, 돌아갈 곳도 지우지 않고 다시 읽는다
    return <MemberError me={me} />;
  }
  if (!me.data) {
    return <Leave to="/login" />;
  }
  target.current ??= takeReturn(me.data) ?? '/home';
  return <Leave to={target.current as '/home'} />;
}

/** 다음 화면이 뜰 때까지 로고를 남겨 둔다 */
function Leave({ to }: { to: '/home' | '/login' }) {
  return (
    <>
      <Splash />
      <Redirect href={to} />
    </>
  );
}

function Splash() {
  useLightStatusBar();
  return (
    <View accessibilityState={{ busy: true }} style={styles.splash}>
      <Image source={require('../../assets/logo.png')} accessibilityLabel="SCENE" style={styles.logo} />
    </View>
  );
}

const styles = StyleSheet.create({
  splash: { flex: 1, alignItems: 'center', justifyContent: 'center', backgroundColor: color.stage },
  logo: { width: size.logo, height: size.logo },
});
