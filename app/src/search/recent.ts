import * as SecureStore from 'expo-secure-store';
import { isWeb } from '../auth/tokens';

/** 최근 검색어. 이 기기에만 두고 로그아웃하면 지운다 (웹은 새로고침하면 사라진다) */
const KEY = 'scene.recentSearches';
const MAX = 6;

let onWeb: string[] = [];

export async function recentSearches(): Promise<string[]> {
  if (isWeb) return onWeb;
  try {
    const saved: unknown = JSON.parse((await SecureStore.getItemAsync(KEY)) ?? '[]');
    return Array.isArray(saved) ? saved.filter((x) => typeof x === 'string') : [];
  } catch {
    return [];
  }
}

export async function rememberSearch(q: string): Promise<void> {
  const next = [q, ...(await recentSearches()).filter((x) => x !== q)].slice(0, MAX);
  if (isWeb) onWeb = next;
  else await SecureStore.setItemAsync(KEY, JSON.stringify(next)).catch(() => {});
}

export async function clearRecent(): Promise<void> {
  onWeb = [];
  if (!isWeb) await SecureStore.deleteItemAsync(KEY).catch(() => {});
}
