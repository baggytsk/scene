import Constants from 'expo-constants';
import { shareLink } from './shareLink';

const KEY = Constants.expoConfig?.extra?.kakaoNativeAppKey as string | undefined;

/** 키 없이 만든 개발 앱에는 버튼을 두지 않는다 */
export const canShareToKakao = !!KEY;

let ready: Promise<void> | undefined;

/**
 * 카카오톡 친구에게 공유 페이지를 보낸다. 제목과 이미지는 카카오가 그 페이지에서 읽으므로 주소만 넘긴다 (회원 정보를 넣지 않는다).
 * 카카오 부품은 누를 때 처음 읽고 켠다 (부품 없이 만든 개발 앱도 열리게). 카카오톡이 없거나 열지 못하면 공유 시트를 연다
 */
export async function shareToKakao(title: string, url: string) {
  try {
    const { isKakaoTalkSharingAvailable, shareScrapTemplate } = await import('@react-native-kakao/share');
    ready ??= import('@react-native-kakao/core').then((core) => core.initializeKakaoSDK(KEY!));
    await ready;
    if (await isKakaoTalkSharingAvailable()) {
      await shareScrapTemplate({ requestUrl: url, useWebBrowserIfKakaoTalkNotAvailable: false });
      return;
    }
  } catch {
    ready = undefined;
  }
  await shareLink(title, url);
}
