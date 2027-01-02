import { useQuery } from '@tanstack/react-query';
import type { components } from './api/schema';
import { API_URL } from './config';

const WAIT_MS = 5000;

async function features() {
  const stop = new AbortController();
  const timer = setTimeout(() => stop.abort(), WAIT_MS);
  try {
    // 로그인을 기다리지 않게 authFetch를 거치지 않는다
    const response = await fetch(`${API_URL}/app/features`, { signal: stop.signal });
    if (!response.ok) throw new Error(`${response.status}`);
    return (await response.json()) as components['schemas']['AppFeatures'];
  } finally {
    clearTimeout(timer);
  }
}

/** 서버에서 켜고 끄는 기능. 켤 때 한 번 읽는다 */
export const useFeatures = () => useQuery({ queryKey: ['app', 'features'], queryFn: features, staleTime: Infinity, gcTime: Infinity });

/** 구글 로그인 버튼을 보일까. 못 읽었거나 이 값이 없는 앞 버전 서버면 숨긴다 */
export const useGoogleLogin = () => useFeatures().data?.googleLogin === true;
