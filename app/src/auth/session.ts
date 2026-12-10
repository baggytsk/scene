import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import { apiError } from '../api/errors';
import type { components } from '../api/schema';
import { hasStoredRefresh, isWeb } from './tokens';

export type Me = components['schemas']['Me'];

export const ME_KEY = ['me'] as const;

/** 지금 로그인한 회원. 로그인하지 않았으면 null (401은 오류가 아니라 '로그인 안 함') */
async function fetchMe(): Promise<Me | null> {
  if (!isWeb && !(await hasStoredRefresh())) {
    return null;
  }
  const { data, error, response } = await api.GET('/me');
  if (data) {
    return data;
  }
  if (response.status === 401) {
    return null;
  }
  throw apiError(error, response);
}

export function useMe() {
  return useQuery({ queryKey: ME_KEY, queryFn: fetchMe, staleTime: 60_000 });
}

/** 로그인 · 가입 · 로그아웃 뒤 회원 정보를 다시 읽게 한다 */
export function useRefreshMe() {
  const client = useQueryClient();
  return () => client.invalidateQueries({ queryKey: ME_KEY });
}
