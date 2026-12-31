import { router, usePathname, useSegments, type Href } from 'expo-router';
import { useEffect, useState, type FormEvent, type ReactNode } from 'react';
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

type MenuItem = { href: string; label: string; icon: 'home' | 'explore' | 'landmark' | 'club' | 'my'; on: (p: string) => boolean };

const COMMON_MENU: MenuItem[] = [
  { href: '/home', label: '홈', icon: 'home', on: (p) => p === '/home' },
  { href: '/events', label: '탐색', icon: 'explore', on: (p) => p.startsWith('/events') || p === '/search' },
  { href: '/clubs', label: '동아리 찾기', icon: 'landmark', on: (p) => p === '/clubs' || p === '/clubs/new' || /^\/clubs\/[^/]+(\/(apply|application))?$/.test(p) },
];

const MEMBER_MENU: MenuItem[] = [
  ...COMMON_MENU,
  { href: '/club', label: '내 동아리', icon: 'club', on: (p) => p === '/club' || /^\/clubs\/[^/]+\/(?!(apply|application)$)./.test(p) },
  { href: '/my', label: '프로필', icon: 'my', on: (p) => p === '/my' || p.startsWith('/me/') },
];

/** 웹의 모든 화면 위에 놓이는 헤더와 모바일 하단 탭 */
export function Frame({ children }: { children: ReactNode }) {
  const [first] = useSegments() as string[];
  useScrollKeys();
  return (
    <div className="frame">
      {/* 시작(/)은 로고만 보인다 */}
      {first ? <Header /> : null}
      <div className="frame-body">{children}</div>
      {first ? <BottomTabs /> : null}
      <DialogHost />
    </div>
  );
}

function Header() {
  const path = usePathname();
  const me = useMe();
  const member = !!me.data;
  const guest = me.isSuccess && !me.data;
  const menu = member ? MEMBER_MENU : COMMON_MENU;
  return (
    <header className="sw header">
      <button className="skip" type="button" onClick={focusMain}>
        본문으로 건너뛰기
      </button>
      <div className="wrap">
        <Go className="logo" href="/home" how="navigate" aria-label="SCENE 홈">
          SCENE.
        </Go>
        <nav className="menu" aria-label="주 메뉴">
          {menu.map((m) => (
            <Go key={m.href} href={m.href} how="navigate" aria-current={m.on(path) ? 'page' : undefined}>
              <Icon name={m.icon} size={18} />
              {m.label}
            </Go>
          ))}
        </nav>
        <div className="head-right">
          <HeadSearch path={path} />
          <Go className="iconbtn head-search-icon" href="/search" aria-label="검색">
            <Icon name="search" />
          </Go>
          {member ? <Bell /> : null}
          {guest ? (
            <Go className="iconbtn" href="/notifications?tab=notice" aria-label="전체 공지">
              <Icon name="megaphone" />
            </Go>
          ) : null}
          {me.data ? <Member photo={me.data.profilePhoto?.thumbUrl} nickname={me.data.nickname} /> : null}
          {guest ? (
            <button className="login" type="button" onClick={() => loginThenReturn(path + window.location.search)}>
              로그인
            </button>
          ) : null}
        </div>
      </div>
    </header>
  );
}

/** 데스크톱 검색 입력. 태블릿 아래에서는 검색 아이콘으로 바뀐다 */
function HeadSearch({ path }: { path: string }) {
  const [text, setText] = useState('');
  useEffect(() => {
    if (path === '/search') setText(new URLSearchParams(window.location.search).get('q') ?? '');
  }, [path]);
  const submit = (e: FormEvent) => {
    e.preventDefault();
    const q = text.trim();
    if (path === '/search') router.setParams({ q: q || undefined });
    else router.push((q ? `/search?q=${encodeURIComponent(q)}` : '/search') as Href);
  };
  return (
    <form className="head-search" role="search" onSubmit={submit}>
      <button className="head-search-submit" type="submit" aria-label="행사, 클래스, 동아리 검색하기">
        <Icon name="search" size={18} />
      </button>
      <input type="search" value={text} onChange={(e) => setText(e.target.value)} maxLength={30} autoComplete="off" placeholder="행사, 클래스, 동아리 검색" aria-label="행사, 클래스, 동아리 검색" />
    </form>
  );
}

function Bell() {
  const count = useUnreadCount().data ?? 0;
  return (
    <Go className="iconbtn" href="/notifications" aria-label={count ? `알림 ${count}개 안 읽음` : '알림'}>
      <Icon name="bell" />
      {count ? (
        <span className="numbadge" aria-hidden="true">
          {count > 99 ? '99+' : count}
        </span>
      ) : null}
    </Go>
  );
}

function Member({ photo, nickname }: { photo?: string; nickname: string }) {
  return (
    <Go className="head-me" href="/my" how="navigate" aria-label="프로필">
      {photo ? <img className="avatar small" src={photo} alt="" /> : <span className="avatar small">{[...nickname][0]}</span>}
    </Go>
  );
}

/** 모바일 하단 탭. 회원은 프로필, 게스트는 로그인으로 끝난다 */
function BottomTabs() {
  const path = usePathname();
  const me = useMe();
  const count = useUnreadCount().data ?? 0;
  // 회원인지 알기 전, 그리고 이용할 수 없는 회원(정지 · 탈퇴 대기)에게는 그리지 않는다. 못 읽으면 로그인 없이 보는 탭만
  if (me.isPending || (me.data && me.data.status !== 'ACTIVE')) return null;
  const member = !!me.data;
  const tabs: MenuItem[] = member
    ? [
        { href: '/home', label: '홈', icon: 'home', on: (p) => p === '/home' },
        { href: '/events', label: '탐색', icon: 'explore', on: (p) => p.startsWith('/events') || p === '/search' },
        { href: '/club', label: '동아리', icon: 'club', on: (p) => p === '/club' || p.startsWith('/clubs') },
        { href: '/my', label: '프로필', icon: 'my', on: (p) => p === '/my' || p.startsWith('/me/') || p === '/notifications' },
      ]
    : [
        { href: '/home', label: '홈', icon: 'home', on: (p) => p === '/home' },
        { href: '/events', label: '탐색', icon: 'explore', on: (p) => p.startsWith('/events') || p === '/search' },
        { href: '/clubs', label: '동아리', icon: 'club', on: (p) => p.startsWith('/clubs') },
      ];
  return (
    <nav className="sw tabbar" aria-label="하단 탭">
      {tabs.map((t) => (
        <Go key={t.href} href={t.href} how="navigate" aria-current={t.on(path) ? 'page' : undefined} aria-label={t.label === '프로필' && count ? `프로필, 안 읽은 알림 ${count}건` : undefined}>
          <Icon name={t.icon} />
          <span>{t.label}</span>
          {t.label === '프로필' && count ? (
            <span className="numbadge" aria-hidden="true">
              {count > 99 ? '99+' : count}
            </span>
          ) : null}
        </Go>
      ))}
      {member || !me.isSuccess ? null : (
        <button type="button" onClick={() => loginThenReturn(path + window.location.search)}>
          <Icon name="my" />
          <span>로그인</span>
        </button>
      )}
    </nav>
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
