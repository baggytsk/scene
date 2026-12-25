import { usePathname, useSegments } from 'expo-router';
import { useEffect, type ReactNode } from 'react';
import { loginThenReturn } from '../auth/returnTo';
import { useMe } from '../auth/session';
import { useUnreadCount } from '../notification/api';
import { DialogHost } from './dialog';
import { Go } from './Go';
import { Icon } from './Icon';
import './scene.css';
import { focusMain } from './Page';
import { installTheme } from './theme';

installTheme();

const MENU = [
  { href: '/home', label: '홈', on: (p: string) => p === '/home' },
  { href: '/events', label: '탐색', on: (p: string) => p.startsWith('/events') },
  { href: '/clubs', label: '동아리 찾기', on: (p: string) => p === '/clubs' || p === '/clubs/new' || /^\/clubs\/[^/]+$/.test(p) },
  { href: '/club', label: '내 동아리', on: (p: string) => p === '/club' || /^\/clubs\/[^/]+\/./.test(p) },
  { href: '/my', label: '프로필', on: (p: string) => p === '/my' || p.startsWith('/me/') },
];

/** 웹의 모든 화면 위에 놓이는 헤더. 새로 그리지 않은 화면도 이 아래에서 지금 모양으로 보인다 */
export function Frame({ children }: { children: ReactNode }) {
  const [first] = useSegments() as string[];
  useScrollKeys();
  return (
    <div className="frame">
      {/* 시작(/)은 로고만 보인다 */}
      {first ? <Header /> : null}
      <div className="frame-body">{children}</div>
      <DialogHost />
    </div>
  );
}

function Header() {
  const path = usePathname();
  const me = useMe();
  return (
    <header className="sw header">
      <button className="skip" type="button" onClick={focusMain}>
        본문으로 건너뛰기
      </button>
      <div className="wrap">
        <Go className="logo" href="/home" how="navigate" aria-label="SCENE 홈">
          SCENE
        </Go>
        <nav className="menu" aria-label="주 메뉴">
          {MENU.map((m) => (
            <Go key={m.href} href={m.href} how="navigate" aria-current={m.on(path) ? 'page' : undefined}>
              {m.label}
            </Go>
          ))}
        </nav>
        <div className="head-right">
          <Go className="iconbtn" href="/search" aria-label="검색">
            <Icon name="search" />
          </Go>
          <Bell />
          {me.data ? <Member photo={me.data.profilePhoto?.thumbUrl} nickname={me.data.nickname} /> : null}
          {me.isSuccess && !me.data ? (
            <button className="login" type="button" onClick={() => loginThenReturn(path + window.location.search)}>
              로그인
            </button>
          ) : null}
        </div>
      </div>
    </header>
  );
}

/** 로그인 전에는 전체 공지를 여는 입구 (점은 회원에게만) */
function Bell() {
  const count = useUnreadCount().data ?? 0;
  return (
    <Go className="iconbtn" href="/notifications" aria-label={count ? `알림 ${count}개 안 읽음` : '알림'}>
      <Icon name="bell" />
      {count ? <span className="dot" /> : null}
    </Go>
  );
}

function Member({ photo, nickname }: { photo?: string; nickname: string }) {
  return (
    <Go className="iconbtn head-me" href="/my" how="navigate" aria-label="프로필">
      {photo ? <img className="avatar small" src={photo} alt="" /> : <span className="avatar small">{[...nickname][0]}</span>}
    </Go>
  );
}

const SCROLL_KEYS = [' ', 'PageDown', 'PageUp', 'Home', 'End', 'ArrowDown', 'ArrowUp'];

/** 문서가 아니라 화면 안쪽이 스크롤되므로, 아무것도 고르지 않은 채 누른 스크롤 키를 화면으로 넘긴다 */
function useScrollKeys() {
  useEffect(() => {
    const pass = (e: KeyboardEvent) => {
      if (document.activeElement === document.body && SCROLL_KEYS.includes(e.key)) focusMain();
    };
    window.addEventListener('keydown', pass);
    return () => window.removeEventListener('keydown', pass);
  }, []);
}
