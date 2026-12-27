import { Redirect } from 'expo-router';
import { StatusBar } from 'expo-status-bar';
import { useRef } from 'react';
import { StyleSheet, View } from 'react-native';
import { takeReturn } from '../auth/returnTo';
import { useMe, useMemberKnown } from '../auth/session';
import { MemberError } from '../auth/WithdrawalGate';
import { Text } from '../ui/kit';
import { color, space, type } from '../ui/tokens';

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
    return <Redirect href="/login" />;
  }
  target.current ??= takeReturn(me.data) ?? '/home';
  return <Redirect href={target.current as '/home'} />;
}

function Splash() {
  return (
    <View style={styles.splash}>
      <StatusBar style="light" />
      <Text style={styles.brand}>SCENE.</Text>
      <Text style={styles.line}>대학 댄스씬을 한 곳에서</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  splash: { flex: 1, alignItems: 'center', justifyContent: 'center', gap: space.sm, paddingHorizontal: space.page, backgroundColor: color.primary },
  brand: { ...type.splash, color: color.onPrimary },
  line: { ...type.label, color: color.fillStrong },
});
