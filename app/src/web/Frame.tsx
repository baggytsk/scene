import type { ReactNode } from 'react';

/** 앱은 틀이 없다. 웹은 Frame.web.tsx가 헤더를 얹는다 */
export function Frame({ children }: { children: ReactNode }) {
  return children;
}
