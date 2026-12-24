import { router, type Href } from 'expo-router';
import type { AnchorHTMLAttributes, MouseEvent } from 'react';

/** 앱 안으로 가는 링크. 새 탭 · 새 창으로 열기는 브라우저에 맡긴다 */
export function Go({ href, how = 'push', onClick, ...rest }: Omit<AnchorHTMLAttributes<HTMLAnchorElement>, 'href'> & { href: string; how?: 'push' | 'navigate' | 'replace' }) {
  const go = (e: MouseEvent<HTMLAnchorElement>) => {
    onClick?.(e);
    if (e.defaultPrevented || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
    e.preventDefault();
    router[how](href as Href);
  };
  return <a {...rest} href={href} onClick={go} />;
}

/** 다른 사이트로 가는 링크. 새 창으로 열고, 서버가 준 주소라도 http(s)만 */
export function Out({ href, ...rest }: AnchorHTMLAttributes<HTMLAnchorElement>) {
  return <a {...rest} href={href && /^https?:\/\//i.test(href) ? href : undefined} target="_blank" rel="noopener noreferrer" />;
}
