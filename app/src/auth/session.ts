import { isCancelledError, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import { apiError } from '../api/errors';
import type { components } from '../api/schema';
import { exceptMe, queryClient } from '../queryClient';
import { hasStoredRefresh, isWeb } from './tokens';

export type Me = components['schemas']['Me'];

export const ME_KEY = ['me'] as const;

let known = false;

/**
 * 누가 쓰고 있는지(로그인하지 않은 것까지) 서버에서 한 번이라도 알아냈나. 모르는 동안에는 화면을 그리지 않는다.
 * 로그인 직후 읽지 못하면 다시 모르는 것으로 돌린다
 */
export function useMemberKnown() {
  if (useMe().isSuccess) known = true;
  return known;
}

/** 로그인했는데 누구인지 읽지 못했다. 앞 자료를 비우고 시작 화면에서 다시 읽게 한다 */
export function memberUnknown() {
  known = false;
  queryClient.removeQueries(exceptMe);
  void queryClient.resetQueries({ queryKey: ME_KEY, exact: true });
}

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

/** 막 로그인했거나 탈퇴를 취소한 회원이 누구이고 어떤 상태인지 서버에서 새로 읽는다. 읽지 못하면 던지고, 로그인이 끊겼으면 null */
export async function readMe(): Promise<Me | null> {
  // 로그인하기 전에 떠난 조회의 '로그인 안 함'을 받지 않게
  await queryClient.cancelQueries({ queryKey: ME_KEY, exact: true });
  try {
    return await queryClient.fetchQuery({ queryKey: ME_KEY, queryFn: fetchMe, retry: 2 });
  } catch (e) {
    // 읽는 사이 서버가 로그인을 끊어 자료를 비웠다 (sessionEnded). 못 읽은 것이 아니라 로그아웃이다
    if (isCancelledError(e)) return null;
    throw e;
  }
}

export function useMe() {
  return useQuery({ queryKey: ME_KEY, queryFn: fetchMe, staleTime: 60_000 });
}

/** 로그인 · 가입 · 로그아웃 뒤 회원 정보를 다시 읽게 한다 */
export function useRefreshMe() {
  const client = useQueryClient();
  return () => {
    // 행사 상세의 좋아요 · 신청 · 관리 칸은 보는 사람마다 다르다
    void client.invalidateQueries({ queryKey: ['events'] });
    return client.invalidateQueries({ queryKey: ME_KEY });
  };
}
