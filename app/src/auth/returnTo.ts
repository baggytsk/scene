import { router } from 'expo-router';
import { isWeb } from './tokens';

/**
 * 로그인으로 보내기 전에 보던 앱 주소를 기억했다가, 로그인 · 가입이 끝나면 그리로 돌려보낸다.
 * 앱은 메모리, 웹은 sessionStorage (카카오에 다녀오며 페이지가 새로 열리므로). 10분이 지나면 버린다.
 */
const KEY = 'scene.returnTo';
const TTL_MS = 10 * 60 * 1000;

type Saved = { path: string; at: number };
let memory: Saved | null = null;

function read(): Saved | null {
  if (!isWeb) {
    return memory;
  }
  try {
    const raw = window.sessionStorage.getItem(KEY);
    return raw ? (JSON.parse(raw) as Saved) : null;
  } catch {
    return null;
  }
}

function write(value: Saved | null) {
  if (!isWeb) {
    memory = value;
    return;
  }
  try {
    if (value) {
      window.sessionStorage.setItem(KEY, JSON.stringify(value));
    } else {
      window.sessionStorage.removeItem(KEY);
    }
  } catch {
    // 저장소를 못 쓰면 돌아오기만 빠진다
  }
}

/** 앱 안 주소만 받는다 */
function safe(path: string): boolean {
  return path.startsWith('/') && !path.startsWith('//') && !path.includes('\\');
}

export function rememberReturn(path: string) {
  if (safe(path)) {
    write({ path, at: Date.now() });
  }
}

export function forgetReturn() {
  write(null);
}

/** 한 번 꺼내고 지운다 */
export function takeReturn(): string | null {
  const saved = read();
  write(null);
  if (!saved || Date.now() - saved.at > TTL_MS || !safe(saved.path)) {
    return null;
  }
  return saved.path;
}

let ask: (() => void) | undefined;

/** 로그인 안내 시트(LoginHost)가 자리를 잡으면 알려 준다 */
export function onLoginNeeded(open: (() => void) | undefined) {
  ask = open;
}

/** 로그인이 필요한 동작에서: 돌아올 주소를 기억하고 로그인 시트를 연다 */
export function loginThenReturn(path: string) {
  rememberReturn(path);
  if (ask) {
    ask();
  } else {
    router.push('/login');
  }
}
