import { useQuery } from '@tanstack/react-query';
import * as SecureStore from 'expo-secure-store';
import { isWeb } from '../auth/tokens';
import { queryClient } from '../queryClient';

/** 홈 바로가기로 정한 공간. 이 폰에만 두고 로그아웃하거나 새로 로그인하면 지운다. 웹에는 설정이 없다 */
const KEY = 'scene.reserveShortcut';
const QUERY = ['device', 'reserve-shortcut'] as const;

export type Saved = { clubId: string; resourceId: string };

async function read(): Promise<Saved | null> {
  if (isWeb) return null;
  try {
    const saved = JSON.parse((await SecureStore.getItemAsync(KEY)) ?? 'null') as Partial<Saved> | null;
    return typeof saved?.clubId === 'string' && typeof saved.resourceId === 'string' ? { clubId: saved.clubId, resourceId: saved.resourceId } : null;
  } catch {
    return null;
  }
}

/** null이면 마지막 예약한 곳을 따른다 */
export async function saveShortcut(next: Saved | null): Promise<void> {
  queryClient.setQueryData(QUERY, next);
  if (isWeb) return;
  await (next ? SecureStore.setItemAsync(KEY, JSON.stringify(next)) : SecureStore.deleteItemAsync(KEY)).catch(() => {});
}

export const clearShortcut = () => saveShortcut(null);

export const useSavedShortcut = () => useQuery({ queryKey: QUERY, queryFn: read, staleTime: Infinity });
