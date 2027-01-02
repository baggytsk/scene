import * as SecureStore from 'expo-secure-store';
import * as WebBrowser from 'expo-web-browser';
import { ShownError } from '../api/errors';
import { API_URL, APP_SCHEME } from '../config';
import type { BrowserProvider } from './browserLogin';
import { randomValue, sha256 } from './pkce';
import { isWeb } from './tokens';
import { withdraw } from './withdrawal';

/**
 * 탈퇴하기 전에 가입한 곳(카카오 · 구글)에서 다시 로그인해 본인인지 확인한다. 로그인과 주소(scene://me/withdraw) · 저장 칸이 따로라
 * 서로의 코드를 쓰지 않는다. 앱은 돌아오면 바로 신청하고, 웹은 페이지가 새로 열리므로 탈퇴하기를 한 번 더 누른다.
 */
const KEY = 'scene.pkce.withdrawal';
const TTL_MS = 10 * 60 * 1000;
const WEB_CHOICE = 'scene.withdraw.deletePosts';

type Started = { verifier: string; deletePosts: boolean; at: number };

/** 창을 닫으면 아무 일도 없다 (Android는 딥링크가 먼저 와도 창이 이렇게 닫히고, 탈퇴 화면이 이어서 처리한다) */
export async function startBrowserWithdrawal(provider: BrowserProvider, deletePosts: boolean): Promise<void> {
  if (isWeb) {
    window.sessionStorage.setItem(WEB_CHOICE, String(deletePosts));
    window.location.assign(`${API_URL}/auth/${provider}/authorize?client=web&purpose=withdrawal`);
    return;
  }
  const verifier = randomValue();
  await SecureStore.setItemAsync(KEY, JSON.stringify({ verifier, deletePosts, at: Date.now() } satisfies Started));
  const url =
    `${API_URL}/auth/${provider}/authorize?client=app&purpose=withdrawal` +
    `&code_challenge=${await sha256(verifier)}&code_challenge_method=S256`;
  const result = await WebBrowser.openAuthSessionAsync(url, `${APP_SCHEME}://me/withdraw`);
  if (result.type !== 'success') {
    return;
  }
  const params = new URL(result.url.replace(/^[a-z][a-z0-9+.-]*:\/\//, 'https://app/')).searchParams;
  const code = params.get('code');
  if (!code) {
    throw new ShownError(PROOF_FAILED);
  }
  await withdrawWithCode(code);
}

export const PROOF_FAILED = '본인 확인을 하지 못했어요. 다시 해 주세요.';

let handling: { code: string; done: Promise<void> } | null = null;

/** 창의 결과와 딥링크로 두 번 와도 같은 코드는 한 번만 보낸다 */
export function withdrawWithCode(code: string): Promise<void> {
  if (handling?.code !== code) {
    handling = { code, done: send(code) };
  }
  return handling.done;
}

/** 이 기기에서 방금 시작한 것이 아니면 보내지 않는다 (남이 만든 링크) */
async function send(code: string): Promise<void> {
  const raw = await SecureStore.getItemAsync(KEY);
  await SecureStore.deleteItemAsync(KEY);
  const started = raw ? (JSON.parse(raw) as Started) : null;
  if (!started || Date.now() - started.at > TTL_MS) {
    throw new ShownError(PROOF_FAILED);
  }
  // 이름은 kakao지만 구글의 코드도 여기로 보낸다 (어느 쪽인지는 서버가 안다)
  await withdraw({ deletePosts: started.deletePosts, kakao: { code, codeVerifier: started.verifier } });
}

/** 웹: 본인 확인을 하러 가기 전에 고른 것 */
export const webDeletePosts = () => isWeb && window.sessionStorage.getItem(WEB_CHOICE) === 'true';
