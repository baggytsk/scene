import { router, usePathname } from 'expo-router';
import { useEffect } from 'react';
import { isWeb } from './tokens';

/**
 * 로그인으로 보내기 전에 보던 앱 주소를 기억했다가, 로그인 · 가입이 끝나면 그리로 돌려보낸다.
 * 앱은 메모리, 웹은 sessionStorage (카카오에 다녀오며 페이지가 새로 열리므로). 10분이 지나면 버린다.
 * 로그인이 끊겨서 기억한 주소는 그 회원이 다시 로그인했을 때만 쓴다 (한 기기를 여럿이 쓸 때 남의 화면으로 가지 않게).
 */
const KEY = 'scene.returnTo';
const TTL_MS = 10 * 60 * 1000;

/** member: 로그인이 끊긴 회원의 공개 번호. 로그인하지 않고 둘러보다 기억했거나, 회원 정보를 읽기 전에 끊긴 주소에는 없다 */
type Saved = { path: string; at: number; member?: string; expired?: boolean };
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

/**
 * 시작 · 로그인 화면을 떠나 다음 화면으로. 앱은 그 아래에 홈이 이미 깔려 있다:
 * 홈으로 갈 때 새로 얹으면 홈이 두 겹이 되어 뒤로를 두 번 눌러야 닫힌다
 */
export function leaveTo(path: string) {
  if (path === '/home' && !isWeb) {
    router.dismissTo('/home');
  } else {
    router.replace(path as '/home');
  }
}

/** 한 번 꺼내고 지운다. 정지 · 탈퇴 대기 회원은 그 화면이 먼저라 돌려보내지 않는다. 막 가입했으면 null을 넘긴다. 내 정보를 읽지 못했으면 부르지 않는다 (주소가 사라진다) */
export function takeReturn(me: { publicId: string; status: string } | null): string | null {
  const saved = read();
  write(null);
  if (!saved || Date.now() - saved.at > TTL_MS || !safe(saved.path)) {
    return null;
  }
  if ((me && me.status !== 'ACTIVE') || (saved.member && saved.member !== me?.publicId)) {
    return null;
  }
  return saved.path;
}

/** 가입으로 넘어갔다: 끊긴 회원과 다른 사람이므로 그 주소를 지운다. 둘러보다 누른 동작은 가입한 뒤에 이어지므로 남긴다 */
export function forgetExpired() {
  if (read()?.expired) {
    write(null);
  }
}

/** 탭 위에 쌓인 화면을 닫는다 */
export function closeStacked() {
  if (router.canDismiss()) {
    router.dismissAll();
  }
}

export const hasReturn = () => read() !== null;

/** 다시 로그인하기를 누른 때부터 10분을 센다 */
export function touchReturn() {
  const saved = read();
  if (saved) {
    write({ ...saved, at: Date.now() });
  }
}

/** 돌아오면 안 되는 곳: 로그인 · 가입 · 탈퇴 화면과 관리자 화면 */
const NOT_BACK = ['/login', '/signup', '/auth', '/me/withdraw', '/admin'];

/** 보던 화면이 아니라 로그인하며 지나는 곳 */
const PASSING = ['/', '/login', '/auth'];

let shown = '/';

/** 지금 보이는 화면의 주소를 알아 둔다 (물음표 뒤는 빠진다). 루트에 하나만 */
export function ShownPath() {
  const path = usePathname();
  useEffect(() => {
    shown = path;
  }, [path]);
  return null;
}

/** 서버가 로그인을 끊었을 때 보던 화면을 기억한다. 방금 연 주소라 회원 정보를 읽기 전이면 번호가 없다 (앞 회원이 보던 화면이 아니다) */
export function rememberExpired(member?: string) {
  if (PASSING.includes(shown)) {
    // 로그인을 마치거나 다시 읽던 중에 또 끊겼다. 앞서 기억한 주소를 지우지 않는다
    return;
  }
  const back = safe(shown) && !NOT_BACK.some((p) => shown === p || shown.startsWith(`${p}/`));
  write(back ? { path: shown, at: Date.now(), member, expired: true } : null);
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
