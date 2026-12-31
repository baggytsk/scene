import type { ReactNode } from 'react';

/** 루트 Stack의 화면 하나를 감싼다. 앱은 그대로 두고, 웹만 틀을 씌운다 (ScreenFrame.web.tsx) */
export function ScreenFrame({ children }: { name: string; params?: object; children: ReactNode }) {
  return <>{children}</>;
}
