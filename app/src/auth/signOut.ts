import { router } from 'expo-router';
import { queryClient } from '../queryClient';
import { clearShortcut } from '../reservation/shortcut';
import { clearRecent } from '../search/recent';
import { logout } from './tokens';

let ending: Promise<void> | null = null;

/** 로그아웃하고 로그인 화면으로 */
export async function signOut() {
  await logout();
  await clearRecent();
  await clearShortcut();
  // 화면을 먼저 옮긴 뒤 비운다: 떠 있는 탭이 토큰 없이 다시 읽지 않게
  router.replace('/login');
  queryClient.clear();
}

/** 서버가 세션을 끊었을 때. 로그인해 있던 화면에서만 로그아웃한다 (둘러보기는 그대로, 동시에 온 401은 한 번만) */
export function sessionEnded(): Promise<void> {
  if (ending) {
    return ending;
  }
  if (queryClient.getQueryData(['me']) == null) {
    return Promise.resolve();
  }
  ending = signOut().finally(() => {
    ending = null;
  });
  return ending;
}
