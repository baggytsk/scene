import { router, useLocalSearchParams } from 'expo-router';
import { useEffect, useState } from 'react';
import { ScrollView, View } from 'react-native';
import { AppleButton, startAppleLogin } from '../auth/AppleLogin';
import { startKakaoLogin } from '../auth/kakao';
import { loginError } from '../auth/loginError';
import { forgetReturn, hasReturn, touchReturn } from '../auth/returnTo';
import { IconCircle } from '../ui/blocks';
import { Button, ErrorText, Screen, Sub, Text, Title } from '../ui/kit';
import { color, space, type } from '../ui/tokens';

const FEATURES = [
  { icon: 'events', title: '행사 찾기', sub: '배틀, 공연, 세션을 날짜로 확인해요' },
  { icon: 'club', title: '동아리 활동', sub: '공지, 게시판, 부원 관리를 함께해요' },
  { icon: 'clock', title: '연습실 예약', sub: '빈 시간을 보고 바로 신청해요' },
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
        <View style={{ flex: 1, justifyContent: 'center', gap: space.sm }}>
          <Title>다시 로그인해 주세요</Title>
          <Sub>{hasReturn() ? '로그인이 풀렸어요. 로그인하면 보던 화면으로 돌아가요.' : '로그인이 풀렸어요.'}</Sub>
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
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ paddingTop: 84, gap: space.sm }}>
        <Text style={type.logo}>SCENE.</Text>
        <Text style={type.slogan}>{'대학 댄스씬을\n한 곳에서'}</Text>
        <View style={{ gap: 18, paddingTop: space.lg }}>
          {FEATURES.map((f) => (
            <View key={f.title} style={{ flexDirection: 'row', alignItems: 'center', gap: space.lg }}>
              <IconCircle icon={f.icon} />
              <View style={{ flex: 1, gap: 2 }}>
                <Text style={type.rowTitle}>{f.title}</Text>
                <Text style={[type.rowSub, { color: color.sub }]}>{f.sub}</Text>
              </View>
            </View>
          ))}
        </View>
      </ScrollView>
    </Screen>
  );
}
