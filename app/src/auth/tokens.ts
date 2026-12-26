import * as SecureStore from 'expo-secure-store';
import { Platform } from 'react-native';
import { API_URL } from '../config';
import type { components } from '../api/schema';

/**
 * 토큰 보관. 앱: Access는 메모리, Refresh는 보안 저장소. 웹: 둘 다 서버 쿠키(JS가 못 읽음)라 여기선 아무것도 들지 않는다.
 * refresh는 한 번에 하나만 (동시에 401을 받은 요청은 같은 약속을 기다린다). 웹은 탭 사이도 navigator.locks로 한 줄.
 */
export type TokenResponse = components['schemas']['TokenResponse'];

export const isWeb = Platform.OS === 'web';
const REFRESH_KEY = 'scene.refresh';
/** 애플로 로그인한 기기에만 있는 애플 사용자 ID. 연결을 끊었는지 물어볼 때 쓴다 (apple.ts) */
export const APPLE_USER_KEY = 'scene.apple-user';

let accessToken: string | null = null;
let refreshing: Promise<boolean> | null = null;
/** 들고 있던 로그인을 서버가 받아 주지 않았다. 회원 정보를 읽기 전이어도 로그인해 있던 사람인 것을 안다 */
let dropped = false;

/** 한 번만 알려 준다 (늦게 온 요청이 만료 안내를 또 띄우지 않게) */
export function takeDropped() {
  const was = dropped;
  dropped = false;
  return was;
}

export function currentAccessToken() {
  return accessToken;
}

/** 로그인 · 가입 · refresh 응답을 받으면 */
export async function saveTokens(tokens: TokenResponse) {
  dropped = false;
  if (isWeb) {
    return;
  }
  // 회전된 새 Refresh를 다른 일보다 먼저 저장한다 (늦으면 재사용 감지로 세션이 끊긴다)
  if (tokens.refreshToken) {
    await SecureStore.setItemAsync(REFRESH_KEY, tokens.refreshToken);
  }
  accessToken = tokens.accessToken ?? null;
}

export async function clearTokens() {
  accessToken = null;
  if (!isWeb) {
    await SecureStore.deleteItemAsync(REFRESH_KEY);
    await SecureStore.deleteItemAsync(APPLE_USER_KEY);
  }
}

export async function hasStoredRefresh() {
  return isWeb ? true : (await SecureStore.getItemAsync(REFRESH_KEY)) != null;
}

/** true = 새 토큰을 받음, false = 다시 로그인해야 함. 네트워크 오류는 그대로 던진다(저장을 지우지 않음) */
export function refreshOnce(): Promise<boolean> {
  if (!refreshing) {
    refreshing = (isWeb ? withWebLock(refreshNow) : refreshNow()).finally(() => {
      refreshing = null;
    });
  }
  return refreshing;
}

async function refreshNow(): Promise<boolean> {
  let init: RequestInit;
  if (isWeb) {
    init = { method: 'POST', credentials: 'include' };
  } else {
    const refreshToken = await SecureStore.getItemAsync(REFRESH_KEY);
    if (!refreshToken) {
      return false;
    }
    init = {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ refreshToken }),
    };
  }
  const response = await fetch(`${API_URL}/auth/refresh`, init);
  if (response.ok) {
    await saveTokens(await response.json());
    return true;
  }
  if (response.status === 401) {
    await clearTokens();
    dropped = true;
    return false;
  }
  throw new Error(`refresh ${response.status}`);
}

function withWebLock(task: () => Promise<boolean>): Promise<boolean> {
  const locks = (globalThis.navigator as Navigator | undefined)?.locks;
  return locks ? locks.request('scene-refresh', task) : task();
}

/** 서버 세션을 끊고 저장을 지운다. 서버 응답이 실패해도 기기에서는 로그아웃한다 */
export async function logout() {
  try {
    if (isWeb) {
      await fetch(`${API_URL}/auth/logout`, { method: 'POST', credentials: 'include' });
    } else {
      const refreshToken = await SecureStore.getItemAsync(REFRESH_KEY);
      if (refreshToken) {
        await fetch(`${API_URL}/auth/logout`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ refreshToken }),
        });
      }
    }
  } catch {
    // 오프라인이어도 기기에서는 끊는다
  } finally {
    await clearTokens();
  }
}
