import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { Image, ScrollView, StyleSheet, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { AppleButton, startAppleLogin } from '../auth/AppleLogin';
import { startKakaoLogin } from '../auth/kakao';
import { loginError } from '../auth/loginError';
import { forgetReturn, hasReturn, touchReturn } from '../auth/returnTo';
import { LoginWall } from '../auth/LoginWall';
import { Button, Text, useStacked } from '../ui/kit';
import { color, size, space, type } from '../ui/tokens';
import { useLightStatusBar } from '../ui/useLightStatusBar';

/** S-02 로그인 · 회원가입. 카카오 + iOS 앱은 애플 (네이버 · 구글은 그 기능 때 버튼을 보인다) */
export default function Login() {
  const { error, expired } = useLocalSearchParams<{ error?: string; expired?: string }>();
  // 로그인이 풀려서 왔으면 그것부터 알린다
  const ended = expired === '1';
  const insets = useSafeAreaInsets();
  const [busy, setBusy] = useState<'kakao' | 'apple' | undefined>();
  const [failed, setFailed] = useState<string | undefined>();
  const message = failed ?? loginError(error);

  useLightStatusBar();
  const stacked = useStacked();

  const kakao = async () => {
    if (ended) touchReturn();
    setBusy('kakao');
    setFailed(undefined);
    try {
      await startKakaoLogin();
    } catch {
      setFailed('서버에 연결하지 못했어요. 잠시 뒤 다시 해 주세요.');
    } finally {
      setBusy(undefined);
    }
  };

  const apple = async () => {
    if (ended) touchReturn();
    setBusy('apple');
    setFailed(undefined);
    setFailed(await startAppleLogin());
    setBusy(undefined);
  };

  const look = () => {
    forgetReturn();
    router.replace('/home');
  };

  return (
    <View style={styles.stage}>
      {stacked ? null : <LoginWall />}
      <ScrollView style={{ flex: 1 }} showsVerticalScrollIndicator={false} contentContainerStyle={[styles.words, { paddingTop: insets.top + space.xxl }]}>
        <Image source={require('../../assets/logo.png')} accessibilityLabel="SCENE" style={styles.logo} />
        <Text accessibilityRole="header" maxFontSizeMultiplier={1.4} style={[type.stage, { color: color.onPrimary }]}>
          {ended ? '다시 로그인해 주세요' : '대학 댄스씬을\n한 곳에서'}
        </Text>
        {ended ? <Text style={[type.label, { color: color.onStageSub }]}>{hasReturn() ? '로그인이 풀렸어요. 보던 화면으로 돌아가요.' : '로그인이 풀렸어요.'}</Text> : null}
      </ScrollView>
      <View style={[styles.buttons, { paddingBottom: Math.max(insets.bottom, space.lg) }]}>
        {message ? (
          <Text accessibilityLiveRegion="polite" style={[type.label, { color: color.onStageError, textAlign: 'center' }]}>
            {message}
          </Text>
        ) : null}
        <Button variant="kakao" label="카카오로 시작하기" onPress={kakao} busy={busy === 'kakao'} disabled={busy === 'apple'} />
        <AppleButton stage onPress={apple} busy={busy !== undefined} />
        <Button variant="stage" label="로그인 없이 둘러보기" onPress={look} />
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  stage: { flex: 1, backgroundColor: color.stage },
  words: { flexGrow: 1, justifyContent: 'flex-end', gap: space.lg, paddingHorizontal: space.page, paddingBottom: space.xl },
  logo: { width: size.logoSm, height: size.logoSm },
  buttons: { gap: space.md, paddingHorizontal: space.page },
});
