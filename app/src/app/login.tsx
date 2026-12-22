import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { View } from 'react-native';
import { startKakaoLogin } from '../auth/kakao';
import { forgetReturn } from '../auth/returnTo';
import { Button, ErrorText, Screen, Sub, Title } from '../ui/kit';
import { space } from '../ui/tokens';

const ERRORS: Record<string, string> = {
  SIGNUP_EXPIRED: '가입 시간이 지났어요. 다시 로그인해 주세요.',
  ALREADY_SIGNED_UP: '이미 가입한 계정이에요. 다시 로그인해 주세요.',
};

/** S-02 로그인 · 회원가입. 카카오만 동작 (네이버 · 구글 · 애플은 그 기능 때 버튼을 보인다) */
export default function Login() {
  const { error } = useLocalSearchParams<{ error?: string }>();
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState<string | undefined>();
  const message = failed ?? (error ? (ERRORS[error] ?? '로그인하지 못했어요. 다시 해 주세요.') : undefined);

  const kakao = async () => {
    setBusy(true);
    setFailed(undefined);
    try {
      await startKakaoLogin();
    } catch {
      setFailed('서버에 연결하지 못했어요. 잠시 뒤 다시 해 주세요.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <Screen
      footer={
        <>
          <ErrorText>{message}</ErrorText>
          <Button variant="kakao" label="카카오로 시작하기" onPress={kakao} busy={busy} />
          <Button
            variant="plain"
            label="로그인 없이 둘러보기"
            onPress={() => {
              forgetReturn();
              router.replace('/home');
            }}
          />
        </>
      }
    >
      <View style={{ flex: 1, paddingTop: 96, gap: space.sm }}>
        <Title>SCENE</Title>
        <Sub>대학 댄스씬을 한 곳에서</Sub>
      </View>
    </Screen>
  );
}
