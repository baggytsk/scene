import { QueryClientProvider } from '@tanstack/react-query';
import { FontDisplay, useFonts } from 'expo-font';
import { Stack } from 'expo-router';
import * as SplashScreen from 'expo-splash-screen';
import { StatusBar } from 'expo-status-bar';
import { View } from 'react-native';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import { AppleBridge } from '../auth/AppleLogin';
import { LoginHost } from '../auth/LoginHost';
import { ShownPath } from '../auth/returnTo';
import { MemberScreen, WithdrawalGate } from '../auth/WithdrawalGate';
import { isWeb } from '../auth/tokens';
import { clearExports } from '../event/exportCsv';
import { PushBridge } from '../notification/PushBridge';
import { queryClient } from '../queryClient';
import { ConfirmHost, iconFonts } from '../ui/kit';
import { OfflineBanner } from '../ui/OfflineBanner';
import { ScreenFrame } from '../ui/ScreenFrame';
import { font } from '../ui/tokens';
import { UpdateGate } from '../update/UpdateGate';
import { Frame } from '../web/Frame';

// 지난번에 내려받은 참가자 명단 파일을 앱을 켤 때 지운다
clearExports();

// 첫 화면을 그릴 때까지 로고를 그대로 둔다 (사이에 흰 화면이 끼지 않게)
if (!isWeb) {
  void SplashScreen.preventAutoHideAsync();
  SplashScreen.setOptions({ fade: true, duration: 200 });
}

/** 처음 여는 화면은 옆에서 밀려오지 않고 로고에서 서서히 바뀐다 */
const FADE = ['(tabs)', 'login'];

/** 주소 · 새로고침 · 링크로 /clubs/… 에 바로 들어와도 아래에 탭이 깔려 뒤로 갈 곳이 있다 */
export const unstable_settings = { anchor: '(tabs)' };

/** 웹은 받는 동안 시스템 글꼴로 보인다. 앱은 파일 그대로 넘긴다 */
const pretendard = (file: number) => (isWeb ? { uri: file as unknown as string, display: FontDisplay.SWAP } : file);

export default function RootLayout() {
  // 앱은 글꼴을 다 읽기 전엔 그리지 않는다 (스플래시가 그대로 보임). 실패해도 시스템 글꼴로 진행
  // 웹은 기다리지 않는다: 글꼴 5MB를 받는 동안 화면이 비지 않게 시스템 글꼴로 먼저 그린다
  const [loaded, failed] = useFonts({
    [font.medium]: pretendard(require('../../assets/fonts/Pretendard-Medium.otf')),
    [font.semibold]: pretendard(require('../../assets/fonts/Pretendard-SemiBold.otf')),
    [font.bold]: pretendard(require('../../assets/fonts/Pretendard-Bold.otf')),
    ...iconFonts,
  });
  if (!isWeb && !loaded && !failed) {
    return null;
  }
  return (
    <QueryClientProvider client={queryClient}>
      <SafeAreaProvider>
        <StatusBar style="dark" />
        {isWeb ? null : <PushBridge />}
        <AppleBridge />
        <ShownPath />
        {/* 줄이 나오면 아래 화면이 위 안전 영역을 다시 재도록 따로 감싼다 */}
        <View style={{ flex: 1 }} onLayout={isWeb ? undefined : () => SplashScreen.hide()}>
          <OfflineBanner />
          <SafeAreaProvider>
            <Frame>
              <Stack screenOptions={({ route }) => ({ headerShown: false, ...(!isWeb && FADE.includes(route.name) ? { animation: 'fade' as const } : null) })} screenLayout={({ route, children }) => (
                  <MemberScreen start={route.name === 'index'}>
                    <ScreenFrame name={route.name} params={route.params}>
                      {children}
                    </ScreenFrame>
                  </MemberScreen>
                )} />
            </Frame>
          </SafeAreaProvider>
        </View>
        <LoginHost />
        <ConfirmHost />
        <WithdrawalGate />
        <UpdateGate />
      </SafeAreaProvider>
    </QueryClientProvider>
  );
}
