import { router } from 'expo-router';
import * as SecureStore from 'expo-secure-store';
import type { components } from '../api/schema';
import { exceptMe, queryClient } from '../queryClient';
import { clearShortcut } from '../reservation/shortcut';
import { closeStacked, takeReturn } from './returnTo';
import { memberUnknown, readMe } from './session';
import { signupDraft } from './signupDraft';
import { APPLE_USER_KEY, saveTokens } from './tokens';
import { notifyWithdrawalCanceled } from './withdrawal';

type LoginResponse = components['schemas']['TokenResponse'] | components['schemas']['SignupResponse'];

/**
 * 앱 소셜 로그인의 마지막 (카카오 · 애플 공통): 처음 온 사람은 가입 화면, 회원은 보던 곳이나 홈으로.
 * appleUser는 애플 로그인일 때만. 다른 방법으로 로그인하면 앞 사람의 값을 지운다
 */
export async function finishLogin(data: LoginResponse, appleUser?: string): Promise<void> {
  if (appleUser) {
    await SecureStore.setItemAsync(APPLE_USER_KEY, appleUser);
  } else {
    await SecureStore.deleteItemAsync(APPLE_USER_KEY);
  }
  // 로그아웃을 거치지 않고 로그인이 사라졌으면(앱을 지웠다 다시 깔기 등) 앞 사람의 것이 폰에 남아 있다
  await clearShortcut();
  if ('signupToken' in data && data.signupToken) {
    signupDraft.start(data.signupToken);
    router.replace('/signup');
    return;
  }
  await saveTokens(data as Parameters<typeof saveTokens>[0]);
  // 앞 사람의 동아리 · 권한 캐시가 남지 않게 (질의 키에 회원 구분이 없다).
  // clear()는 아래에 깔린 화면의 질의를 끊어 놓아 다시 읽지 않으므로, 비우고 다시 읽는 reset
  // 누구인지 먼저 읽는다: 활동 회원일 때만 다시 읽고, 대기 · 정지 회원이면 비우기만 한다 (막힌 조회가 나가지 않게)
  const me = await readMe().catch(() => undefined);
  if (me === undefined) {
    // 읽지 못했으면 돌아갈 곳을 지우지 않고 시작 화면에서 다시 읽는다
    memberUnknown();
    router.replace('/');
    return;
  }
  if (me === null) {
    // 그 사이 서버가 끊었다. 만료 안내(sessionEnded)가 이미 떴다
    return;
  }
  if (me.status === 'ACTIVE') {
    void queryClient.resetQueries(exceptMe);
  } else {
    queryClient.removeQueries(exceptMe);
    closeStacked();
  }
  router.replace((takeReturn(me) ?? '/home') as '/home');
  // 앞 버전 서버는 로그인하면 탈퇴를 바로 취소한다
  if ('withdrawalCanceled' in data && data.withdrawalCanceled) {
    notifyWithdrawalCanceled();
  }
}
