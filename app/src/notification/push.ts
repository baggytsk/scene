import Constants from 'expo-constants';
import * as Notifications from 'expo-notifications';
import { AndroidImportance, IosAuthorizationStatus } from 'expo-notifications';
import * as SecureStore from 'expo-secure-store';
import { Linking, Platform } from 'react-native';
import { api } from '../api/client';
import { isWeb } from '../auth/tokens';
import { confirm, notify } from '../ui/kit';

/** 앱이 앞에 떠 있을 때도 배너를 보인다 */
export function setUpForeground() {
  if (isWeb) {
    return;
  }
  Notifications.setNotificationHandler({
    handleNotification: async () => ({
      shouldShowBanner: true,
      shouldShowList: true,
      shouldPlaySound: true,
      shouldSetBadge: false,
    }),
  });
  if (Platform.OS === 'android') {
    // 서버가 channelId 'default'로 보낸다
    void Notifications.setNotificationChannelAsync('default', {
      name: '알림',
      importance: AndroidImportance.HIGH,
    });
  }
}

async function granted(): Promise<boolean> {
  const status = await Notifications.getPermissionsAsync();
  return status.granted || status.ios?.status === IosAuthorizationStatus.PROVISIONAL;
}

/** 폰 권한이 있으면 이 기기를 등록한다 (앱을 열 때마다, 토큰이 바뀌면 갱신). 등록됐는지를 돌려준다 */
export async function registerIfPermitted(): Promise<boolean> {
  if (isWeb || !(await granted())) {
    return false;
  }
  try {
    const projectId = Constants.expoConfig?.extra?.eas?.projectId ?? Constants.easConfig?.projectId;
    const token = (await Notifications.getExpoPushTokenAsync({ projectId })).data;
    const { response } = await api.PUT('/me/push-device', {
      body: { token, platform: Platform.OS === 'ios' ? 'IOS' : 'ANDROID' },
    });
    if (!response.ok) {
      throw new Error(`push-device ${response.status}`);
    }
    return true;
  } catch (e) {
    // 시뮬레이터 · 네트워크 문제 등. 알림함은 그대로 쓴다
    console.warn('푸시 등록 실패', e);
    return false;
  }
}

const ASKED_KEY = 'push-asked';

/**
 * 처음 알림이 필요한 행동(가입 신청 · 동아리 만들기 · 예약 · '신청했어요' 표시) 뒤에 한 번만 묻는다 (FN-34).
 * 이유를 알고 받는 권한 요청이라 첫 실행 때 묻지 않는다.
 */
export async function askAfterAction(): Promise<void> {
  if (isWeb || (await SecureStore.getItemAsync(ASKED_KEY)) || (await granted())) {
    return;
  }
  await SecureStore.setItemAsync(ASKED_KEY, '1');
  if (!(await confirm('알림을 켤까요?', '원하는 소식만 골라서 알려드려요.', '알림 켜기', 'primary', '나중에 하기'))) {
    return;
  }
  if ((await Notifications.requestPermissionsAsync()).granted) {
    await registerIfPermitted();
  }
}

/** 마이 탭에서 켤 때: 폰 권한을 받고 등록한다. 폰 설정에서 꺼 두었으면 설정으로 안내 */
export async function enableOnDevice(): Promise<boolean> {
  if (isWeb) {
    return false;
  }
  if (!(await granted())) {
    const asked = await Notifications.requestPermissionsAsync();
    if (!asked.granted) {
      if (await confirm('폰 알림이 꺼져 있어요', '설정에서 SCENE 알림을 켜 주세요.', '설정 열기', 'primary')) {
        await Linking.openSettings();
      }
      return false;
    }
  }
  // 등록이 안 됐으면 켜진 것으로 보이지 않게 알리고, 서버 설정도 켜지 않는다
  if (!(await registerIfPermitted())) {
    notify('폰 알림을 켜지 못했어요', '이 기기를 등록하지 못했어요. 잠시 뒤 다시 해 주세요.');
    return false;
  }
  return true;
}
