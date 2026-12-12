import * as Crypto from 'expo-crypto';
import { router } from 'expo-router';
import * as SecureStore from 'expo-secure-store';
import * as WebBrowser from 'expo-web-browser';
import { api } from '../api/client';
import { ApiError, apiError } from '../api/errors';
import { API_URL, APP_REDIRECT } from '../config';
import { queryClient } from '../queryClient';
import { takeReturn } from './returnTo';
import { signupDraft } from './signupDraft';
import { isWeb, saveTokens } from './tokens';

/**
 * 카카오 로그인. 웹은 서버로 이동하고 서버가 쿠키를 구워 돌려보낸다.
 * 앱은 PKCE verifier를 보안 저장소에 두고 시스템 브라우저로 서버 → 카카오 → 서버 → scene://auth?code=… 로 돌아온다.
 * 돌아오는 길은 둘(인증 창의 결과 · 카톡 앱을 거친 딥링크)이라 handleAppRedirect가 먼저 온 쪽 하나만 교환한다.
 */
const VERIFIER_KEY = 'scene.pkce';

export async function startKakaoLogin(): Promise<void> {
  if (isWeb) {
    window.location.assign(`${API_URL}/auth/kakao/authorize?client=web`);
    return;
  }
  const verifier = base64url(Crypto.getRandomBytes(32));
  const challenge = base64url(
    new Uint8Array(await Crypto.digest(Crypto.CryptoDigestAlgorithm.SHA256, new TextEncoder().encode(verifier))),
  );
  await SecureStore.setItemAsync(VERIFIER_KEY, verifier);
  const url =
    `${API_URL}/auth/kakao/authorize?client=app` +
    `&code_challenge=${challenge}&code_challenge_method=S256`;
  const result = await WebBrowser.openAuthSessionAsync(url, APP_REDIRECT);
  if (result.type === 'success') {
    await handleAppRedirect(result.url);
  }
  // dismiss · cancel은 아무것도 하지 않는다: Android는 딥링크가 먼저 오면 창이 이렇게 닫히고, 그쪽이 처리한다
}

let handling: { code: string; done: Promise<void> } | null = null;

/** scene://auth?code=…(개발 빌드는 scene-dev://) 또는 ?error=… 를 처리한다. 같은 code는 한 번만 */
export function handleAppRedirect(url: string): Promise<void> {
  const params = new URL(url.replace(/^[a-z][a-z0-9+.-]*:\/\//, 'https://app/')).searchParams;
  const code = params.get('code');
  if (!code) {
    router.replace({ pathname: '/login', params: { error: params.get('error') ?? 'LOGIN_FAILED' } });
    return Promise.resolve();
  }
  if (handling?.code === code) {
    return handling.done;
  }
  handling = { code, done: exchange(code) };
  return handling.done;
}

async function exchange(code: string): Promise<void> {
  const codeVerifier = await SecureStore.getItemAsync(VERIFIER_KEY);
  await SecureStore.deleteItemAsync(VERIFIER_KEY);
  if (!codeVerifier) {
    router.replace({ pathname: '/login', params: { error: 'LOGIN_FAILED' } });
    return;
  }
  const { data, error, response } = await api.POST('/auth/app/exchange', { body: { code, codeVerifier } });
  if (!data) {
    const problem = apiError(error, response).problem;
    router.replace({ pathname: '/login', params: { error: problem.code } });
    if (response.status >= 500) {
      throw new ApiError(problem);
    }
    return;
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
}

function base64url(bytes: Uint8Array): string {
  let binary = '';
  bytes.forEach((b) => {
    binary += String.fromCharCode(b);
  });
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}
