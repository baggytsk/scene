import type { ReactNode } from 'react';

export type ClubSection = 'home' | 'reservations' | 'board' | 'members' | 'activity' | 'items' | 'manage';

/** 앱에서는 그대로. 웹에서만 왼쪽 서브 사이드바가 붙는다 (ClubShell.web.tsx) */
export function ClubShell({ children }: { clubId: string; active?: ClubSection; children: ReactNode }) {
  return <>{children}</>;
}
