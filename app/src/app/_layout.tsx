import { QueryClientProvider } from '@tanstack/react-query';
import { useFonts } from 'expo-font';
import { Stack } from 'expo-router';
import { StatusBar } from 'expo-status-bar';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import { AppleBridge } from '../auth/AppleLogin';
import { LoginHost } from '../auth/LoginHost';
import { isWeb } from '../auth/tokens';
import { clearExports } from '../event/exportCsv';
import { PushBridge } from '../notification/PushBridge';
import { queryClient } from '../queryClient';
import { ConfirmHost, iconFonts } from '../ui/kit';
import { font } from '../ui/tokens';
import { UpdateGate } from '../update/UpdateGate';
import { Frame } from '../web/Frame';

// 지난번에 내려받은 참가자 명단 파일을 앱을 켤 때 지운다
clearExports();

/** 주소 · 새로고침 · 링크로 /clubs/… 에 바로 들어와도 아래에 탭이 깔려 뒤로 갈 곳이 있다 */
export const unstable_settings = { anchor: '(tabs)' };

export default function RootLayout() {
  // 글꼴을 다 읽기 전엔 그리지 않는다 (native는 스플래시가 그대로 보임). 실패해도 시스템 글꼴로 진행
  const [loaded, failed] = useFonts({
    [font.medium]: require('../../assets/fonts/Pretendard-Medium.otf'),
    [font.semibold]: require('../../assets/fonts/Pretendard-SemiBold.otf'),
    [font.bold]: require('../../assets/fonts/Pretendard-Bold.otf'),
    ...iconFonts,
  });
  if (!loaded && !failed) {
    return null;
  }
  return (
    <QueryClientProvider client={queryClient}>
      <SafeAreaProvider>
        <StatusBar style="dark" />
        {isWeb ? null : <PushBridge />}
        <AppleBridge />
        <Frame>
          <Stack screenOptions={{ headerShown: false }} />
        </Frame>
        <LoginHost />
        <ConfirmHost />
        <UpdateGate />
      </SafeAreaProvider>
    </QueryClientProvider>
  );
}
