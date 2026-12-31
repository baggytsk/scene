import { useEffect, useRef } from 'react';

/** 옆으로 넘기는 메뉴에서 지금 고른 것이 화면 밖이면 보이는 곳으로 옮긴다 (휴대폰 너비). on이 바뀔 때마다 */
export function useCurrentInView(on: string) {
  const nav = useRef<HTMLElement>(null);
  useEffect(() => {
    const box = nav.current;
    const item = box?.querySelector<HTMLElement>('[aria-current="page"]');
    if (!box || !item || box.scrollWidth <= box.clientWidth) return;
    const a = box.getBoundingClientRect();
    const b = item.getBoundingClientRect();
    if (b.left < a.left || b.right > a.right) box.scrollLeft += b.left - a.left - (a.width - b.width) / 2;
  }, [on]);
  return nav;
}
