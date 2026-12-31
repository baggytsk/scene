import { createContext, useContext, type ReactNode } from 'react';

/** 웹에서 본문을 넓게 쓰는 자리인지 (동아리 서브 사이드바 옆 등). 앱에서는 Screen이 이 값을 보지 않는다 */
const WideContext = createContext(false);

export function WideProvider({ children }: { children: ReactNode }) {
  return <WideContext.Provider value>{children}</WideContext.Provider>;
}

export const useWide = () => useContext(WideContext);
