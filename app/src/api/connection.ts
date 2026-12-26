import { useSyncExternalStore } from 'react';

/**
 * 서버와 이어져 있는가. 네트워크 상태를 따로 묻지 않고 요청이 실패한 것으로 안다.
 * 어떤 응답이든(오류 응답도) 오면 이어진 것이다. 시각은 앱 전체에서 마지막으로 받은 응답 하나
 */
type Connection = { lost: boolean; lastAt?: number };

let state: Connection = { lost: false };
let lastAt: number | undefined;
const listeners = new Set<() => void>();

function set(next: Connection) {
  state = next;
  listeners.forEach((l) => l());
}

export function reached() {
  lastAt = Date.now();
  if (state.lost) set({ lost: false });
}

/** 화면을 떠나며 그만둔 요청은 끊김이 아니다 */
export function failed(e: unknown) {
  if ((e as { name?: string } | null)?.name !== 'AbortError' && !state.lost) set({ lost: true, lastAt });
}

export const useConnection = () =>
  useSyncExternalStore(
    (listener) => {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    () => state,
    () => state,
  );
