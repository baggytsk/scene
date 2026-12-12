import { QueryClientProvider } from '@tanstack/react-query';
import { Stack } from 'expo-router';
import { StatusBar } from 'expo-status-bar';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import { isWeb } from '../auth/tokens';
import { PushBridge } from '../notification/PushBridge';
import { queryClient } from '../queryClient';

/** 주소 · 새로고침 · 링크로 /clubs/… 에 바로 들어와도 아래에 탭이 깔려 뒤로 갈 곳이 있다 */
export const unstable_settings = { anchor: '(tabs)' };

export default function RootLayout() {
  return (
    <QueryClientProvider client={queryClient}>
      <SafeAreaProvider>
        <StatusBar style="dark" />
        {isWeb ? null : <PushBridge />}
        <Stack screenOptions={{ headerShown: false }} />
      </SafeAreaProvider>
    </QueryClientProvider>
  );
}
