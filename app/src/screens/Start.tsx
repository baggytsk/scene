import { Redirect, useLocalSearchParams } from 'expo-router';
import { StatusBar } from 'expo-status-bar';
import { useEffect, useRef } from 'react';
import { StyleSheet, View } from 'react-native';
import { takeReturn } from '../auth/returnTo';
import { useMe } from '../auth/session';
import { notifyWithdrawalCanceled } from '../auth/withdrawal';
import { Text } from '../ui/kit';
import { color, space, type } from '../ui/tokens';

/**
 * S-01 시작: 저장된 로그인으로 회원을 읽어 홈 또는 로그인으로.
 * 웹 카카오 로그인은 서버가 여기(/)로 돌려보내므로, 로그인 전에 보던 곳이 있으면 그리로 간다.
 */
export default function Start() {
  const me = useMe();
  const target = useRef<string | null>(null);
  // 웹: 탈퇴를 신청한 사람이 다시 로그인하면 서버가 이 표시를 붙여 돌려보낸다
  const canceled = useLocalSearchParams<{ withdrawalCanceled?: string }>().withdrawalCanceled === '1' && !!me.data;
  useEffect(() => {
    if (canceled) {
      notifyWithdrawalCanceled();
    }
  }, [canceled]);
  if (me.isPending) {
    return <Splash />;
  }
  if (!me.data) {
    return <Redirect href="/login" />;
  }
  target.current ??= takeReturn() ?? '/home';
  return <Redirect href={target.current as '/home'} />;
}

function Splash() {
  return (
    <View style={styles.splash}>
      <StatusBar style="light" />
      <View style={styles.circle} />
      <Text style={styles.brand}>SCENE.</Text>
      <Text style={styles.line}>대학 댄스씬을 한 곳에서</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  splash: { flex: 1, justifyContent: 'flex-end', gap: space.sm, paddingHorizontal: 30, paddingBottom: 107, overflow: 'hidden', backgroundColor: color.primary },
  circle: { position: 'absolute', top: -66, right: -100, width: 250, height: 250, borderRadius: 125, backgroundColor: color.primarySoft },
  brand: { ...type.splash, color: color.onPrimary },
  line: { ...type.label, color: color.fillStrong },
});
