import { router } from 'expo-router';
import { forgetMember, queryClient } from '../queryClient';
import { clearShortcut } from '../reservation/shortcut';
import { clearRecent } from '../search/recent';
import { forgetReturn, rememberExpired } from './returnTo';
import { logout, takeDropped } from './tokens';

let ending: Promise<void> | null = null;

/** 직접 로그아웃하고 로그인 화면으로 */
export async function signOut() {
  forgetReturn();
  await end('/login');
}

async function end(to: '/login' | '/login?expired=1') {
  await logout();
  await clearRecent();
  await clearShortcut();
  // 화면을 먼저 옮긴 뒤 비운다: 떠 있는 탭이 토큰 없이 다시 읽지 않게
  router.replace(to);
  forgetMember();
}

/**
 * 서버가 세션을 끊었을 때. 로그인해 있던 사람만 로그아웃한다 (둘러보기는 그대로, 동시에 온 401은 한 번만).
 * 앱을 다시 켜거나 새로고침하면 회원 정보가 아직 없으므로, 들고 있던 로그인이 거절됐는지로도 안다
 *
 * @param rejected 지금 들고 있는 로그인을 보냈는데 서버가 거절했다
 */
export function sessionEnded(rejected: boolean): Promise<void> {
  if (ending) {
    return ending;
  }
  const me = queryClient.getQueryData<{ publicId: string } | null>(['me']);
  if (!takeDropped() && !rejected && me == null) {
    return Promise.resolve();
  }
  rememberExpired(me?.publicId);
  ending = end('/login?expired=1').finally(() => {
    ending = null;
  });
  return ending;
}
