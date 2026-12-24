import { router } from 'expo-router';
import * as SecureStore from 'expo-secure-store';
import type { components } from '../api/schema';
import { queryClient } from '../queryClient';
import { takeReturn } from './returnTo';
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
  if ('signupToken' in data && data.signupToken) {
    signupDraft.start(data.signupToken);
    router.replace('/signup');
    return;
  }
  await saveTokens(data as Parameters<typeof saveTokens>[0]);
  // 앞 사람의 동아리 · 권한 캐시가 남지 않게 (질의 키에 회원 구분이 없다).
  // clear()는 아래에 깔린 화면의 질의를 끊어 놓아 다시 읽지 않으므로, 비우고 다시 읽는 reset
  void queryClient.resetQueries();
  router.replace((takeReturn() ?? '/home') as '/home');
  if ('withdrawalCanceled' in data && data.withdrawalCanceled) {
    notifyWithdrawalCanceled();
  }
}
