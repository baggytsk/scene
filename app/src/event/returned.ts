import { useEffect, useRef } from 'react';
import { AppState } from 'react-native';

/** 이미 물은 행사. 앱을 켜 둔 동안 같은 행사는 다시 묻지 않는다 */
const asked = new Set<string>();

/**
 * 신청 주소로 나갔다가 앱으로 돌아왔을 때 한 번 부른다 (앱만. 웹은 새 탭으로 열려 돌아온 때를 모른다).
 * 돌려준 함수는 나가기 직전에 부른다.
 */
export function useAskOnReturn(eventId: string, ask: () => void) {
  const trip = useRef<'none' | 'leaving' | 'away'>('none');
  const latest = useRef(ask);
  useEffect(() => {
    latest.current = ask;
  });
  useEffect(() => {
    const change = AppState.addEventListener('change', (state) => {
      if (state === 'background' && trip.current === 'leaving') trip.current = 'away';
      if (state === 'active' && trip.current === 'away') {
        trip.current = 'none';
        asked.add(eventId);
        latest.current();
      }
    });
    return () => change.remove();
  }, [eventId]);
  return () => {
    if (!asked.has(eventId)) trip.current = 'leaving';
  };
}
