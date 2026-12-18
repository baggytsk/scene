import { Platform, Share } from 'react-native';
import { notify } from '../ui/kit';

/** 공유 시트(카톡 · 인스타 · 복사). 웹은 브라우저 공유, 없으면 복사 */
export async function shareLink(title: string, url: string) {
  if (Platform.OS !== 'web') {
    // iOS는 url, Android는 message를 쓴다
    await Share.share(Platform.OS === 'ios' ? { url, title } : { message: url, title });
    return;
  }
  const nav = typeof navigator === 'undefined' ? undefined : navigator;
  if (nav?.share) {
    try {
      await nav.share({ title, url });
      return;
    } catch (e) {
      if (e instanceof Error && e.name === 'AbortError') {
        return;
      }
    }
  }
  if (nav?.clipboard) {
    await nav.clipboard.writeText(url);
    notify('링크를 복사했어요', url);
    return;
  }
  notify('링크', url);
}
