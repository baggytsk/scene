import { router, useLocalSearchParams } from 'expo-router';
import { useEffect, useState } from 'react';
import { ScrollView, View } from 'react-native';
import { AppleButton, startAppleLogin } from '../auth/AppleLogin';
import { startKakaoLogin } from '../auth/kakao';
import { loginError } from '../auth/loginError';
import { forgetReturn, hasReturn, touchReturn } from '../auth/returnTo';
import { Button, ErrorText, Icon, Screen, Sub, Text, Title } from '../ui/kit';
import { space, type } from '../ui/tokens';

const FEATURES = [
  { icon: 'events', title: '행사 찾기' },
  { icon: 'landmark', title: '동아리 활동' },
  { icon: 'clock', title: '연습실 예약' },
] as const;

/** S-02 로그인 · 회원가입. 카카오 + iOS 앱은 애플 (네이버 · 구글은 그 기능 때 버튼을 보인다) */
export default function Login() {
  const { error, expired } = useLocalSearchParams<{ error?: string; expired?: string }>();
  const [ended, setEnded] = useState(expired === '1');
  // 이미 로그인 화면에 있을 때 끊긴 것도 알린다
  useEffect(() => {
    if (expired === '1') setEnded(true);
  }, [expired]);
  const [busy, setBusy] = useState<'kakao' | 'apple' | undefined>();
  const [failed, setFailed] = useState<string | undefined>();
  const message = failed ?? loginError(error);

  const kakao = async () => {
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
    setBusy('apple');
    setFailed(undefined);
    setFailed(await startAppleLogin());
    setBusy(undefined);
  };

  const look = () => {
    forgetReturn();
    router.replace('/home');
  };

  if (ended) {
    const again = () => {
      touchReturn();
      setEnded(false);
    };
    return (
      <Screen
        footer={
          <>
            <Button label="로그인하기" onPress={again} />
            <Button variant="plain" label="로그인 없이 둘러보기" onPress={look} />
          </>
        }
      >
        <View style={{ flex: 1, alignItems: 'center', justifyContent: 'center', gap: space.sm }}>
          <Text style={[type.logo, { paddingBottom: space.lg }]}>SCENE.</Text>
          <Title>다시 로그인해 주세요</Title>
          <Sub>{hasReturn() ? '로그인이 풀렸어요. 보던 화면으로 돌아가요.' : '로그인이 풀렸어요.'}</Sub>
        </View>
      </Screen>
    );
  }

  return (
    <Screen
      footer={
        <>
          <ErrorText>{message}</ErrorText>
          <Button variant="kakao" label="카카오로 시작하기" onPress={kakao} busy={busy === 'kakao'} disabled={busy === 'apple'} />
          <AppleButton onPress={apple} busy={busy !== undefined} />
          <Button
            variant="plain"
            label="로그인 없이 둘러보기"
            onPress={look}
          />
        </>
      }
    >
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ flexGrow: 1, justifyContent: 'center', gap: space.lg, paddingVertical: space.xxl }}>
        <Text style={type.logo}>SCENE.</Text>
        <Text style={type.slogan}>{'대학 댄스씬을\n한 곳에서'}</Text>
        <View style={{ gap: 22, paddingTop: space.xl }}>
          {FEATURES.map((f) => (
            <View key={f.title} style={{ flexDirection: 'row', alignItems: 'center', gap: space.lg }}>
              <Icon name={f.icon} />
              <Text style={type.bodyStrong}>{f.title}</Text>
            </View>
          ))}
        </View>
      </ScrollView>
    </Screen>
  );
}
